# Zero Trace — System Architecture

## 1. Architectural Principles

Zero Trace is a decentralized, peer-to-peer (P2P) encrypted Android messenger designed around strict architectural invariants:

- **Zero Central Messaging Infrastructure**: No central messaging server, user registry, chat database, account service, file hosting server, or cloud push relay.
- **No Mandatory Accounts**: Local cryptographic device identity generated on first launch via `SecureRandom` and protected by Android Keystore.
- **Strict Local-Only Offline Storage**: Encrypted SQLite persistence via Room where every message payload, group key, and session secret is encrypted with an Android Keystore AES-256-GCM master key before hitting disk. `android:allowBackup="false"` disables cloud Auto Backup.
- **No Hidden Fallbacks**: No automatic TURN relay, SFU, or third-party cloud queue. When direct P2P connectivity fails due to symmetric NAT or firewalls, Zero Trace surfaces an explicit diagnostic and offers manual QR/invitation exchange.

## 2. Module & Package Layout

```text
app/src/main/java/com/
├── example/
│   ├── MainActivity.kt              # Edge-to-edge host Activity, deep-link handler, FLAG_SECURE
│   └── ui/theme/                    # Dark-first Material 3 Color, Typography (Space Grotesk, Inter, JetBrains Mono), Theme
└── zerotrace/
    ├── domain/
    │   ├── model/                   # Pure Kotlin immutable domain models (Identity, Peer, Message, Group, Call, FileTransfer)
    │   └── repository/              # Repository interfaces (Identity, Peer, Message, Group, File, Settings)
    ├── security/
    │   ├── LocalMasterKeyProvider.kt # Android Keystore AES-256-GCM hardware-backed key wrapper + JVM test provider
    │   ├── CryptoEngine.kt          # ECDSA-P256, ECDH-P256, HKDF-SHA256, AES-256-GCM, Symmetric Ratchet, ReplayWindow, Safety Numbers
    │   ├── SafeFileValidator.kt     # MIME/extension allowlist, 25 MB limit, path-traversal confinement, SHA-256 verification
    │   └── QrCodeCodec.kt           # ZXing QR generation and CameraX Y-plane QR decoding
    ├── data/
    │   ├── local/                   # Encrypted Room Entities, DAOs, ZeroTraceDatabase, DataStore PrivacySettingsStore
    │   └── repository/              # Encrypted repository implementations wrapping Room + LocalMasterKeyProvider
    ├── networking/
    │   ├── discovery/               # Android NsdManager mDNS LAN discovery + Kademlia-style UDP DHT & PEX bootstrap engine
    │   ├── transport/               # DirectP2PTransport (TCP ServerSocket + direct Socket + authenticated ECDH handshake + framed protocol)
    │   └── peers/                   # PeerConnectionManager coordinating discovery, retries, and live peer reachability
    ├── media/
    │   └── DirectCallEngine.kt      # Direct P2P encrypted voice (AudioRecord/AudioTrack) & video signaling/media session engine
    ├── di/
    │   └── ZeroTraceContainer.kt    # Explicit compile-time constructor-injection container (zero reflection overhead, AGP 9.1 / Kotlin 2.4 compatible)
    └── presentation/
        ├── navigation/              # ZeroTraceNavGraph across all 16 screens with adaptive NavigationBar / NavigationRail
        ├── home/                    # Welcome, IdentityCreation, Home screens
        ├── chat/                    # DirectChat, GroupChat, CreateInvitation, ScanQr, PeerDiscovery, PeerVerification screens
        ├── calls/                   # VoiceCall, VideoCall screens
        ├── files/                   # Direct encrypted chunked FileTransfer screen
        └── settings/                # PrivacySettings, SecuritySettings, StorageManagement, AboutLimitations screens
```

> **DI Rationale**: Explicit constructor-injection via `ZeroTraceContainer` is used instead of the Hilt Gradle bytecode plugin to maintain clean compatibility with AGP 9.1.1 / Kotlin 2.4.21 while preserving identical Clean Architecture dependency inversion and deterministic unit-test injection.

## 3. Cryptographic Protocol Design

Zero Trace uses exclusively standard JCA / Android Keystore primitives (no custom cryptographic algorithms):

| Function | Algorithm / Standard | Notes |
|---|---|---|
| Device Identity Signing | ECDSA (NIST P-256 / `secp256r1`, `SHA256withECDSA`) | Signs peer invitations and handshake transcripts |
| Key Agreement | ECDH (NIST P-256 / `secp256r1`) | Ephemeral session keypairs for forward secrecy |
| Key Derivation | HKDF-SHA256 (RFC 5869 via `HmacSHA256`) | Domain-separated send/receive/chain/media keys |
| Message & File AEAD | AES-256-GCM (`AES/GCM/NoPadding`, 96-bit IV, 128-bit tag) | AAD binds protocol version, peer IDs, type, sequence number |
| Forward Secrecy Ratchet | Symmetric HMAC-SHA256 chain + DH re-keying | Advances per message; zeroizes consumed message keys |
| Replay Protection | 64-packet sliding bitmap + monotonic counter | Drops duplicate or out-of-window sequence numbers |
| Peer Verification | 60-digit Safety Number (`SHA-256` iterated 5,200x) | Deterministic across canonically sorted identity public keys |
| Group Messaging | Epoch-based AES-256-GCM Group Keys | Immediate epoch increment + pairwise E2EE re-key on member removal |
| Local At-Rest Storage | Android Keystore AES-256-GCM Master Key | Encrypts private keys, session keys, group keys, and DB payloads |

## 4. Direct P2P Transport & Discovery

1. **mDNS / NSD (`_zerotrace._tcp.`)**: Announces local Peer ID and TCP listener port on LAN Wi-Fi and discovers peers automatically without external servers.
2. **Kademlia-style UDP DHT & Peer Exchange (PEX)**: Implements a 160-bit XOR routing table (`PING`, `PONG`, `FIND_NODE`, `PEER_EXCHANGE`) over UDP using optional user-configured community bootstrap nodes. Bootstrap nodes only exchange `peerId -> ip:port` routing records and never receive or store messages.
3. **Direct Encrypted TCP Channel**: Connects directly to discovered or QR-invited endpoints, executes a mutually authenticated ephemeral ECDH + ECDSA handshake, and exchanges AES-256-GCM framed envelopes (`TEXT_MESSAGE`, `MESSAGE_EDIT`, `MESSAGE_DELETE`, `MESSAGE_ACK`, `GROUP_*`, `FILE_*`, `CALL_*`).
4. **Offline Policy**: If a peer is unreachable, messages remain in local encrypted Room storage as `PENDING_LOCAL` and are retried directly when the peer reconnects.

## 5. Direct P2P Voice & Video Media Encryption

- Call signaling (`CALL_INVITE`, `CALL_ACCEPT`, `CALL_REJECT`, `CALL_SDP_OFFER`, `CALL_SDP_ANSWER`, `CALL_ICE_CANDIDATE`, `CALL_END`) travels inside the authenticated 1:1 E2EE P2P control session.
- Rather than trusting transport-layer DTLS alone, Zero Trace derives a dedicated per-call 256-bit `mediaKey` via `HKDF-SHA256(sessionSharedSecret, callId || "zero-trace-v1-media")` and encrypts every PCM audio / video frame end-to-end with AES-256-GCM + monotonic frame counter before transmission.
- Direct-only policy: No SFU or TURN servers are used. If symmetric NAT or carrier firewalls block direct sockets, the call fails transparently with an explicit NAT diagnostic.

## 6. Dependencies & Licenses

| Library | Version | License | Purpose |
|---|---|---|---|
| Kotlin & Coroutines | 2.4.21 / 1.10.2 | Apache 2.0 | Language & async Flow concurrency |
| Jetpack Compose BOM & Material 3 | 2024.09.00 | Apache 2.0 | Modern declarative UI |
| Jetpack Navigation Compose | 2.8.9 | Apache 2.0 | Multi-screen navigation |
| AndroidX Room + KSP | 2.7.0 / 2.3.14 | Apache 2.0 | Local SQLite persistence |
| AndroidX DataStore Preferences | 1.1.7 | Apache 2.0 | Local privacy/security settings |
| AndroidX CameraX | 1.5.0 | Apache 2.0 | QR scanner & local video preview |
| ZXing Core | 3.5.3 | Apache 2.0 | Offline QR generation & decoding |
| Coil Compose | 2.7.0 | Apache 2.0 | Local image thumbnail rendering |
| JUnit 4 & Robolectric | 4.13.2 / 4.16.1 | EPL 1.0 / MIT | Automated security & JVM UI tests |

## 7. Build & Installation Instructions

```bash
# Run all automated security, cryptographic, and functional tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Build release APK (when signing keystore env vars are configured)
./gradlew :app:assembleRelease
```
