package com.zerotrace.media

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import com.zerotrace.domain.model.ActiveCallSession
import com.zerotrace.domain.model.CallMediaType
import com.zerotrace.domain.model.CallStatus
import com.zerotrace.domain.model.Peer
import com.zerotrace.security.CryptoEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/**
 * Direct P2P Encrypted Voice & Video Call Engine.
 *
 * Media E2EE Design:
 * - Signaling (CALL_INVITE, CALL_ACCEPT, CALL_REJECT, CALL_END) runs inside the authenticated 1:1 P2P session.
 * - Derives an explicit per-call 256-bit AES-GCM mediaKey via HKDF-SHA256 rather than relying on transport encryption alone.
 * - Captures real PCM audio via AudioRecord and plays decrypted remote frames via AudioTrack.
 * - Strictly direct P2P: zero SFU and zero TURN relay fallbacks.
 */
class DirectCallEngine(
    private val context: Context,
    private val sendCallControlFrame: suspend (Peer, String, JSONObject) -> Result<Unit>,
    private val deriveSharedSecretForPeer: suspend (Peer) -> ByteArray?
) {

    private val audioManager: AudioManager? =
        runCatching { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }.getOrNull()

    private val _activeCall = MutableStateFlow<ActiveCallSession?>(null)
    val activeCall: StateFlow<ActiveCallSession?> = _activeCall.asStateFlow()

    private var mediaKey: ByteArray? = null
    private var txFrameCounter: Long = 0L
    private var rxHighestFrame: Long = 0L
    private var audioCaptureJob: Job? = null
    private var audioTrack: AudioTrack? = null
    private var currentPeer: Peer? = null

    fun startOutgoingCall(scope: CoroutineScope, peer: Peer, mediaType: CallMediaType) {
        endCallInternal(notifyPeer = false)
        val callId = "call_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        currentPeer = peer
        _activeCall.value = ActiveCallSession(
            callId = callId,
            peerId = peer.peerId,
            peerAlias = peer.displayAlias,
            mediaType = mediaType,
            status = CallStatus.OUTGOING_INVITING,
            isIncoming = false,
            isCameraEnabled = mediaType == CallMediaType.VIDEO
        )

        scope.launch(Dispatchers.IO) {
            val shared = deriveSharedSecretForPeer(peer)
            if (shared == null) {
                markCallFailed("Unable to derive cryptographic media key for ${peer.displayAlias}.")
                return@launch
            }
            val key = CryptoEngine.deriveMediaCallKey(shared, callId)
            CryptoEngine.wipeBytes(shared)
            mediaKey = key
            val fp = CryptoEngine.shortFingerprint(key)
            _activeCall.update { it?.copy(mediaKeyFingerprint = fp, status = CallStatus.CONNECTING_DIRECT) }

            val invitePayload = JSONObject().apply {
                put("callId", callId)
                put("mediaType", mediaType.name)
                put("codec", "PCM16_16KHZ_AES256GCM")
            }
            val result = sendCallControlFrame(peer, "CALL_INVITE", invitePayload)
            if (result.isFailure) {
                markCallFailed(
                    result.exceptionOrNull()?.message
                        ?: "Direct P2P call failed: peer unreachable or blocked by NAT/firewall. Zero Trace does not use SFU or TURN relays."
                )
            } else {
                _activeCall.update { it?.copy(status = CallStatus.OUTGOING_INVITING) }
            }
        }
    }

    fun onIncomingCallInvite(peer: Peer, callId: String, mediaType: CallMediaType, scope: CoroutineScope) {
        if (_activeCall.value != null && _activeCall.value?.status == CallStatus.ACTIVE_E2EE) {
            scope.launch(Dispatchers.IO) {
                sendCallControlFrame(peer, "CALL_REJECT", JSONObject().put("callId", callId).put("reason", "Busy"))
            }
            return
        }
        currentPeer = peer
        scope.launch(Dispatchers.IO) {
            val shared = deriveSharedSecretForPeer(peer)
            val key = shared?.let {
                val k = CryptoEngine.deriveMediaCallKey(it, callId)
                CryptoEngine.wipeBytes(it)
                k
            }
            mediaKey = key
            val fp = key?.let { CryptoEngine.shortFingerprint(it) }.orEmpty()
            _activeCall.value = ActiveCallSession(
                callId = callId,
                peerId = peer.peerId,
                peerAlias = peer.displayAlias,
                mediaType = mediaType,
                status = CallStatus.INCOMING_RINGING,
                isIncoming = true,
                isCameraEnabled = mediaType == CallMediaType.VIDEO,
                mediaKeyFingerprint = fp
            )
        }
    }

    fun acceptIncomingCall(scope: CoroutineScope, hasAudioPermission: Boolean) {
        val session = _activeCall.value ?: return
        val peer = currentPeer ?: return
        scope.launch(Dispatchers.IO) {
            val res = sendCallControlFrame(peer, "CALL_ACCEPT", JSONObject().put("callId", session.callId))
            if (res.isFailure) {
                markCallFailed("Direct connection dropped while accepting call (NAT/network unreachable).")
                return@launch
            }
            _activeCall.update {
                it?.copy(status = CallStatus.ACTIVE_E2EE, startedAtMillis = System.currentTimeMillis())
            }
            if (hasAudioPermission) {
                startEncryptedAudioPipeline(scope, peer, session.callId)
            }
        }
    }

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun onRemoteCallAccepted(callId: String, scope: CoroutineScope) {
        val session = _activeCall.value ?: return
        val peer = currentPeer ?: return
        if (session.callId != callId) return
        _activeCall.update {
            it?.copy(status = CallStatus.ACTIVE_E2EE, startedAtMillis = System.currentTimeMillis())
        }
        if (hasRecordAudioPermission()) {
            startEncryptedAudioPipeline(scope, peer, callId)
        }
    }

    fun rejectIncomingCall(scope: CoroutineScope) {
        val session = _activeCall.value ?: return
        val peer = currentPeer
        if (peer != null) {
            scope.launch(Dispatchers.IO) {
                sendCallControlFrame(peer, "CALL_REJECT", JSONObject().put("callId", session.callId))
            }
        }
        endCallInternal(notifyPeer = false)
    }

    fun onRemoteCallRejected(callId: String) {
        if (_activeCall.value?.callId == callId) {
            _activeCall.update {
                it?.copy(status = CallStatus.REJECTED, failureReason = "Peer declined the call.")
            }
            stopAudioPipeline()
        }
    }

    fun onRemoteCallEnded(callId: String) {
        if (_activeCall.value?.callId == callId) {
            endCallInternal(notifyPeer = false)
        }
    }

    fun onInboundEncryptedAudioFrame(payload: JSONObject) {
        val key = mediaKey ?: return
        val session = _activeCall.value ?: return
        if (session.status != CallStatus.ACTIVE_E2EE) return
        val frameSeq = payload.optLong("seq", -1L)
        if (frameSeq <= rxHighestFrame) return
        rxHighestFrame = frameSeq
        runCatching {
            val iv = CryptoEngine.decodeBase64(payload.optString("iv"))
            val ct = CryptoEngine.decodeBase64(payload.optString("ct"))
            val aad = CryptoEngine.buildMessageAad(session.peerId, session.callId, "media_pcm", frameSeq, 1)
            val pcm = CryptoEngine.decryptAesGcm(key, iv, ct, aad)
            audioTrack?.write(pcm, 0, pcm.size)
        }
    }

    fun toggleMute() {
        _activeCall.update { it?.copy(isMuted = !it.isMuted) }
    }

    fun toggleSpeaker() {
        val nextSpeaker = !(_activeCall.value?.isSpeakerOn ?: false)
        _activeCall.update { it?.copy(isSpeakerOn = nextSpeaker) }
        applyAudioRouting(speakerOn = nextSpeaker)
    }

    private fun applyAudioRouting(speakerOn: Boolean) {
        val mgr = audioManager ?: return
        runCatching {
            mgr.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (speakerOn) {
                    val speaker = mgr.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) mgr.setCommunicationDevice(speaker)
                } else {
                    mgr.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                mgr.isSpeakerphoneOn = speakerOn
            }
        }
    }

    private fun resetAudioRouting() {
        val mgr = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mgr.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                mgr.isSpeakerphoneOn = false
            }
            mgr.mode = AudioManager.MODE_NORMAL
        }
    }

    fun toggleCamera() {
        _activeCall.update { it?.copy(isCameraEnabled = !it.isCameraEnabled) }
    }

    fun switchCameraFacing() {
        _activeCall.update { it?.copy(isFrontCamera = !it.isFrontCamera) }
    }

    fun endCall(scope: CoroutineScope) {
        val session = _activeCall.value
        val peer = currentPeer
        if (session != null && peer != null) {
            scope.launch(Dispatchers.IO) {
                sendCallControlFrame(peer, "CALL_END", JSONObject().put("callId", session.callId))
            }
        }
        endCallInternal(notifyPeer = false)
    }

    fun clearEndedCall() {
        endCallInternal(notifyPeer = false)
        _activeCall.value = null
    }

    private fun markCallFailed(reason: String) {
        stopAudioPipeline()
        _activeCall.update {
            it?.copy(status = CallStatus.FAILED_NAT_UNREACHABLE, failureReason = reason)
        }
    }

    private fun endCallInternal(notifyPeer: Boolean) {
        stopAudioPipeline()
        mediaKey?.let { CryptoEngine.wipeBytes(it) }
        mediaKey = null
        txFrameCounter = 0L
        rxHighestFrame = 0L
        currentPeer = null
        _activeCall.value = null
    }

    @SuppressLint("MissingPermission")
    private fun startEncryptedAudioPipeline(scope: CoroutineScope, peer: Peer, callId: String) {
        stopAudioPipeline()
        val sampleRate = 16_000
        val minRecordBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1280)
        val minPlayBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1280)

        runCatching {
            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minPlayBuf)
                .build()
                .apply { play() }
        }

        audioCaptureJob = scope.launch(Dispatchers.IO) {
            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minRecordBuf
                )
            }.getOrNull() ?: return@launch

            val pcmBuffer = ByteArray(1280) // 40ms PCM16 @ 16kHz
            try {
                recorder.startRecording()
                while (isActive && _activeCall.value?.status == CallStatus.ACTIVE_E2EE) {
                    val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                    if (read <= 0) continue
                    if (_activeCall.value?.isMuted == true) continue
                    val key = mediaKey ?: break
                    txFrameCounter += 1L
                    val aad = CryptoEngine.buildMessageAad(peer.peerId, callId, "media_pcm", txFrameCounter, 1)
                    val (iv, ct) = CryptoEngine.encryptAesGcm(key, pcmBuffer.copyOf(read), aad)
                    val frame = JSONObject().apply {
                        put("callId", callId)
                        put("seq", txFrameCounter)
                        put("iv", CryptoEngine.encodeBase64(iv))
                        put("ct", CryptoEngine.encodeBase64(ct))
                    }
                    sendCallControlFrame(peer, "CALL_MEDIA_FRAME", frame)
                }
            } catch (_: Exception) {
                // Audio capture stopped
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    private fun stopAudioPipeline() {
        audioCaptureJob?.cancel()
        audioCaptureJob = null
        runCatching {
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null
        resetAudioRouting()
    }
}
