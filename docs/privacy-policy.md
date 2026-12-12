# Zero Trace — Privacy Policy & Data Handling

## 1. Zero Collection & Zero Central Infrastructure

Zero Trace does **not** operate central servers, user databases, analytics pipelines, advertising SDKs, or cloud storage.

- **No Registration Required**: Zero Trace never asks for an email address, phone number, username, password, or social account.
- **No Cloud Backups**: Messages, files, identities, and settings stay strictly on your device. Android Auto Backup is disabled (`android:allowBackup="false"`).
- **No Telemetry or Tracking**: Zero advertising SDKs, zero behavioral analytics, zero crash-reporting servers, and zero sensitive logging of keys, message content, or peer endpoints.

## 2. Local Storage & Offline Policy

- All stored conversations, peers, and group keys are encrypted using an Android Keystore master key before being saved to the device's local Room SQLite database.
- When a recipient is offline, Zero Trace **does not** upload your message to a server or queue. Pending messages stay encrypted on your device and retry direct peer-to-peer delivery when the recipient becomes reachable.
- Uninstalling Zero Trace or triggering **Local Data Reset** permanently removes your cryptographic identity and message history with no possibility of cloud recovery.

## 3. Permissions Used (Least-Privilege)

| Permission | Purpose | When Requested |
|---|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` | Local mDNS discovery and direct peer-to-peer sockets | Install-time (normal permissions) |
| `CAMERA` | Scanning peer QR invitations and optional direct P2P video calls | Runtime, only when you open QR scanner or video call |
| `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS` | Optional direct P2P voice/video calls | Runtime, only when you start or accept a call |
| File Selection | Zero-permission Android Photo Picker & Storage Access Framework (`OpenDocument`) | No broad storage permissions requested |

## 4. Transparent Metadata & Anonymity Limitations

Zero Trace encrypts message contents, shared files, and call media end-to-end, **but it does not guarantee complete anonymity**:

- Connected peers can see your IP address and device port during direct P2P communication.
- Local network administrators, Wi-Fi operators, and Internet Service Providers (ISPs) can observe IP addresses, connection timing, and packet sizes.
- Optional community bootstrap nodes configured by you can observe which IP addresses participate in peer discovery lookups.
