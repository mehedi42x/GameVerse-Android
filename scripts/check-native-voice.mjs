import fs from 'node:fs';
const read=p=>fs.readFileSync(p,'utf8');
const checks=[
 ['dependency',read('apps/android-kotlin/app/build.gradle.kts').includes('io.github.webrtc-sdk:android:150.7871.10')],
 ['stun',read('apps/android-kotlin/app/src/main/java/com/gameverse/app/data/voice/WebRtcVoiceTransport.kt').includes('stun:stun.l.google.com')],
 ['hysteresis',read('apps/android-kotlin/app/src/main/java/com/gameverse/app/data/voice/WebRtcVoiceTransport.kt').includes('UNSUBSCRIBE_DISTANCE = 22.0')],
 ['position',read('apps/android-kotlin/app/src/main/java/com/gameverse/app/game/GameActivity.kt').includes('NativeRuntime.playerPosition()')],
 ['mic-muted',read('apps/android-kotlin/app/src/main/java/com/gameverse/app/data/voice/WebRtcVoiceTransport.kt').includes('micMuted: Boolean = true')],
];
let fail=0; for(const [n,ok] of checks){console.log(n,ok?'PASS':'FAIL'); if(!ok)fail++;}
process.exit(fail?1:0);
