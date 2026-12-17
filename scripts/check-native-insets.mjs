// Regression check: GameActivity hideSystemBars NPE on Samsung M12.
// window.insetsController's getter dereferences a null internal
// DecorView before setContentView and throws inside the getter, so
// ?. cannot guard it. The fix: only after setContentView, decor.post,
// try-catch, legacy immersive-flag fallback.
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const src = readFileSync(
  join(root, "apps/android-kotlin/app/src/main/java/com/gameverse/app/game/GameActivity.kt"),
  "utf8",
);

let pass = 0;
let fail = 0;
function check(name, ok) {
  if (ok) { pass++; console.log(`PASS ${name}`); }
  else { fail++; console.log(`FAIL ${name}`); }
}

check("no window.insetsController getter use", !src.includes("window.insetsController"));
check("contentViewSet guard field", src.includes("private var contentViewSet = false"));
check("hideSystemBars returns before content view", src.includes("if (!contentViewSet) return"));
const setIdx = src.indexOf("setContentView(root)");
const flagIdx = src.indexOf("contentViewSet = true");
const firstCallIdx = src.indexOf("hideSystemBars()");
check("setContentView before flag before first hide call",
  setIdx !== -1 && flagIdx > setIdx && firstCallIdx > flagIdx);
check("decor.post used", src.includes("decor.post {"));
check("decor.windowInsetsController inside post",
  src.indexOf("decor.windowInsetsController") > src.indexOf("decor.post {"));
check("try-catch around insets controller", /try \{[\s\S]*decor\.windowInsetsController[\s\S]*\} catch/.test(src));
check("legacy fallback flags", src.includes("applyLegacyImmersiveFlags(decor)") &&
  src.includes("SYSTEM_UI_FLAG_IMMERSIVE_STICKY"));
check("finishing/destroyed guard in post", src.includes("if (isFinishing || isDestroyed) return@post"));

console.log(`\n${pass}/${pass + fail} PASS`);
process.exit(fail ? 1 : 0);
