# UltraSend

A native Android LocalSend-compatible client built with Kotlin, Jetpack Compose and Material 3.

UltraSend implements LocalSend protocol v2.2: mutual-TLS HTTP endpoints, UDP multicast
discovery, streaming transfers and PIN-protected receiving.


## Status

- Protocol v2.2: register / info / prepare-upload / upload / cancel
- Mutual TLS with self-signed RSA-2048 identity and certificate pinning
- UDP multicast discovery, manual IP fallback
- Send and receive multiple files with progress and cancellation
- Material 3 UI with dynamic color, incoming request prompt and transfer history
