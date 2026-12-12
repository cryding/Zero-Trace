# Zero Trace — Threat Model & Security Limitations

Zero Trace does **not** claim to be unhackable or to provide complete anonymity. This document defines our security goals, adversary classes, implemented mitigations, and explicit residual risks.

## 1. Assets Protected

1. **Device Identity Private Keys** (ECDSA P-256 signing key & ECDH keypair)
2. **Session & Group Encryption Keys** (ephemeral ratchet keys, group epoch keys, media call keys)
3. **Message Plaintext & Shared Files** (in transit and at rest on device)
4. **Peer Trust State** (verified Safety Numbers and blocklists)

## 2. Threat Analysis

### 2.1 Malicious Peers
- **Threat**: A peer attempts to forge messages, replay captured packets, send oversized/executable files, or stay in a group after removal.
- **Mitigations**:
  - Every invitation and handshake is ECDSA-signed by the peer's long-term identity key.
  - AES-256-GCM AAD binds sender ID, recipient ID, message type, and sequence number.
  - `ReplayWindow` rejects duplicate and stale out-of-window sequence numbers.
  - `SafeFileValidator` enforces a 25 MB cap, strict allowlisted MIME/extensions, blocks `.apk/.dex/.so/.sh/.exe`, verifies SHA-256 checksums, and confines writes with canonical path checks.
  - Removing a group member triggers an immediate epoch increment and fresh AES-256-GCM key distribution to remaining members only.
- **Residual Risk**: A peer who already received a message can screenshot or re-share it out-of-band.

### 2.2 Compromised Devices
- **Threat**: Malware with root privileges or physical access to an unlocked device extracts plaintext or memory contents.
- **Mitigations**:
  - Local master key is generated inside `AndroidKeyStore` (hardware-backed TEE/StrongBox where supported).
  - Message bodies and session keys are encrypted before writing to Room; `android:allowBackup="false"` prevents cloud extraction.
  - Optional `FLAG_SECURE` prevents OS screenshots/recents preview; No-History Mode keeps messages strictly in volatile RAM.
  - Best-effort cryptographic zeroization wipes consumed byte arrays (`Arrays.fill(bytes, 0)`).
- **Residual Risk**: A compromised OS kernel or active screen-recording root malware can capture displayed plaintext. JVM garbage collection may temporarily retain immutable `String` copies in memory.

### 2.3 Network Observers (ISPs, Wi-Fi Operators, Passive Eavesdroppers)
- **Threat**: Passive monitoring or active MITM on Wi-Fi/cellular/ISP links.
- **Mitigations**:
  - All P2P payloads, metadata inside envelopes, files, and call media frames are encrypted end-to-end with AES-256-GCM + ephemeral ECDH.
  - Out-of-band 60-digit Safety Number verification detects active MITM key substitution.
- **Residual Risk**: **Metadata is NOT hidden.** Direct P2P sockets expose source/destination IP addresses, port numbers, connection timestamps, and packet sizes/frequency to network observers and peers. Zero Trace does not route over Tor or mixnets and does **not** guarantee anonymity.

### 2.4 Malicious Discovery / Bootstrap Nodes
- **Threat**: A rogue community DHT bootstrap peer returns fake IP:port endpoints, logs Peer IDs, or conducts eclipse attacks.
- **Mitigations**:
  - Bootstrap nodes never receive message plaintext, group keys, or invitations.
  - Connecting to a spoofed endpoint fails the mutual ECDSA identity handshake unless the attacker holds the target peer's private key (and Safety Number alerts trigger on any key mismatch).
  - Bootstrap list is fully user-configurable and optional; QR/manual invitations and local mDNS work without any bootstrap node.
- **Residual Risk**: Malicious bootstrap nodes can observe which IP addresses query which Peer IDs and can withhold routing information (mitigated by configuring multiple independent bootstrap peers or manual QR invitations).

### 2.5 Lost or Stolen Devices
- **Threat**: Adversary gains physical possession of a locked or unlocked phone.
- **Mitigations**:
  - Android device encryption + Android Keystore protection.
  - Disappearing message timers auto-purge expired records locally.
  - One-tap Emergency Local Data Reset destroys the Keystore master key, Room database, DataStore preferences, and received files directory.
- **Residual Risk**: If the device is unlocked and no screen lock is configured, an attacker can open the app until reset.

### 2.6 Key Compromise
- **Threat**: Long-term identity key or an active session key is disclosed.
- **Mitigations**:
  - Ephemeral ECDH handshakes and per-message HMAC-SHA256 symmetric ratcheting limit past-message exposure (forward secrecy).
  - Users can manually rotate session keys at any time in Security Settings.
- **Residual Risk**: Compromising the long-term ECDSA identity key allows impersonating the user in *future* handshakes until peers remove the compromised identity.

### 2.7 Denial-of-Service (DoS) Risks
- **Threat**: Packet flooding, oversized frame allocation, or malformed invitations crash the app or exhaust storage.
- **Mitigations**:
  - Strict frame length bounds (max 128 KB per wire frame), socket connect/read timeouts, file transfer 25 MB limit, strict JSON & Base64 input validation, and peer blocking that drops incoming connections before decryption.
- **Residual Risk**: Volumetric IP-level flooding against a peer's public IP cannot be filtered inside a mobile app.

## 3. Worldwide Connectivity Limitations

Because Zero Trace refuses to introduce hidden TURN relays, SFUs, or cloud message queues:
- Devices on the same Wi-Fi/LAN connect automatically via mDNS + direct TCP.
- Devices across different NATs/cellular carrier-grade NAT (CGNAT) may fail to establish direct inbound TCP/UDP connections without port forwarding, IPv6 direct reachability, or compatible cone NATs.
- Whenever a direct connection fails, Zero Trace reports the failure honestly rather than silently relaying traffic through a third-party server.
