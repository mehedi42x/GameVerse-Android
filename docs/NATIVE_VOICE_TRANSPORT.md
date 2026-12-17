# Native voice transport

WebRTC audio-only mesh via `io.github.webrtc-sdk:android:150.7871.10`
(maintained libwebrtc, org.webrtc API). Signaling/presence use existing
backend `/api/voice/*`; backend enforces same game+lobby. STUN only,
no TURN/SFU account. Subscribe <=18m, drop >22m, server volume bands,
mic starts muted, permission first, speaker mute sets remote volume 0.

Limits: symmetric NAT may fail without TURN; mesh does not scale to
50 talkers (SFU later); two-phone device test required.
