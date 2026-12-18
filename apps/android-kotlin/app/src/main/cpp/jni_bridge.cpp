// JNI bridge between the Kotlin shell and the native host:
// VulkanRenderer (vulkan_renderer.*), AAudioBackend (aaudio_backend.*,
// implementing gv::audio::IAudioBackend), InputState
// (input_state.hpp), plus the .gvpkg structural verifier
// (gv/gvpkg.hpp) and a dlopen Vulkan capability probe.
//
// Scope: nativeLaunchGame loads the downloaded package (v1 scene
// JSON or .gvpkg v2) into gv::session::GameSession + the generic
// runtime kernel (declared variables/formulas/zones/events/input
// actions/quests/save) and the frame loop ticks both from the
// engine HUD controls, rebuilds the area-streamed textured scene
// mesh as the player moves, samples the protected Boy/Girl pose,
// and presents through the Vulkan textured-scene + GPU/CPU-skinned
// character path. Without a package (host test entry) the MVP
// scene presents instead. Device verification is still required
// before any gameplay claim; status strings report exactly which
// path presented. Voice media transport (WebRTC) is not bundled
// yet; the voice session fails closed.
//
// Threading: lifecycle/render/audio calls are serialised with a mutex
// (they arrive on the UI thread today). Touch/key/axis callbacks only
// touch InputState atomics (+ tone atomics) and never block on it.
#include <jni.h>

#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstdio>
#include <sys/stat.h>
#include <cmath>
#include <fstream>
#include <map>
#include <set>
#include <mutex>
#include <string>
#include <utility>
#include <vector>

#include "aaudio_backend.hpp"
#include "crash_capture.hpp"
#include "gv/gvchar.hpp"
#include "gv/gvpkg.hpp"
#include "gv/runtime/kernel.hpp"
#include "gv/runtime/save.hpp"
#include "gv/scene_render.hpp"
#include "gv/session.hpp"
#include "input_state.hpp"
#include "vulkan_renderer.hpp"

#define GV_LOGI(...) \
  __android_log_print(ANDROID_LOG_INFO, "gv_host", __VA_ARGS__)
#define GV_LOGE(...) \
  __android_log_print(ANDROID_LOG_ERROR, "gv_host", __VA_ARGS__)

namespace {

struct Host {
  std::mutex mutex;
  gv::host::VulkanRenderer renderer;
  gv::host::AAudioBackend audio;
  gv::host::InputState input;
  std::atomic<bool> paused{false};
  // Loaded game session (package scene + protected character).
  std::string package_path;
  std::string entry_scene;
  std::string character;
  // Identity of the loaded package file (size + mtime + content
  // hash). The same path can be overwritten by a game update while
  // this process lives; path alone must not skip the reload.
  std::uint64_t package_fingerprint = 0;
  bool package_fingerprint_valid = false;
  gv::session::GameSession session;
  gv::session::VoiceSession voice;  // no media transport bundled yet
  gv::session::ControlState controls;
  gv::session::GvChar character_asset;
  std::string character_asset_status = "character asset not loaded";
  // Runtime kernel + render state.
  gv::runtime::Kernel kernel;
  std::string kernel_status = "kernel: no package";
  std::string save_status = "save: none";
  std::string last_message;
  gv::render::CharacterMesh character_mesh;
  gv::render::TextureImage character_atlas;
  bool atlas_is_real = false;
  gv::Vec3 mesh_center{1e9f, 0, 1e9f};
  // Resident map: built once, kept in RAM/GPU. resident_all means
  // the whole map fit the device budget -> never rebuild.
  bool resident_all = false;
  float resident_radius = 0;
  std::size_t resident_boxes = 0, resident_total = 0;
  std::vector<gv::render::SceneVertex> cpu_char_vertices;
  // Remote players from room snapshots (Kotlin setRemotePlayers,
  // stride 6 floats: slot, x, y, z, yaw, state). Replaced wholesale
  // on every call; an empty array clears. Rendered each frame as
  // CPU-skinned copies of the protected character mesh appended
  // into remote_vertices/remote_indices (one draw). Guarded by
  // `mutex`, like the rest of the host state.
  struct RemotePlayer {
    int slot = 0;
    float x = 0, y = 0, z = 0, yaw = 0;
    int state = 0;  // RoomProtocol STATE_*: 0 idle .. 5 lie
  };
  std::vector<RemotePlayer> remote_players;
  std::vector<gv::render::SceneVertex> remote_vertices;
  std::vector<std::uint32_t> remote_indices;
  // Frame scratch, capacity retained: no per-frame allocation in
  // pose sampling / skinning (big-engine frame-loop practice).
  std::vector<std::array<float, 16>> bones_scratch;
  std::vector<std::array<float, 16>> remote_bones_scratch;
  std::vector<gv::render::SceneVertex> skin_scratch;
  std::array<float, gv::render::kMaxGpuJoints * 16> packed_scratch{};
  std::vector<gv::runtime::KernelEffect> effects_scratch;
  // Procedural-texture cache (CPU copies), LRU-bounded so switching
  // games cannot grow it without limit. Guarded by `mutex`.
  struct TexCacheEntry {
    gv::render::TextureImage image;
    std::uint64_t last_use = 0;
  };
  std::map<std::string, TexCacheEntry> tex_cache;
  std::uint64_t tex_cache_clock = 0;
  // Last computed status lines, for lock-free-ish reads: a crash
  // handler (CrashCapture) may ask for status while another thread
  // holds `mutex` (possibly the crashing thread itself). Status
  // getters try_lock `mutex`; on failure they return these
  // snapshots instead of deadlocking. `snapshot_mutex` is only ever
  // held for a string copy and is never held while acquiring
  // `mutex`, so the two locks cannot deadlock against each other.
  std::mutex snapshot_mutex;
  std::string renderer_status_snapshot = "Vulkan status not sampled yet";
  std::string session_status_snapshot = "session status not sampled yet";
};

// Room movement state byte -> protected pose (RoomProtocol parity).
gv::session::Pose remotePose(int state) {
  switch (state) {
    case 1: return gv::session::Pose::Walk;
    case 2: return gv::session::Pose::Run;
    case 3: return gv::session::Pose::Jump;
    case 4: return gv::session::Pose::Sit;
    case 5: return gv::session::Pose::Lie;
    default: return gv::session::Pose::Idle;
  }
}

// Device memory budget for the resident map mesh: 1/8 of total
// RAM, clamped 96..640 MiB. The map loads once up to this budget
// and stays resident; no load/delete streaming churn.
std::size_t residentBudgetBytes() {
  long pages = sysconf(_SC_PHYS_PAGES);
  long pageSize = sysconf(_SC_PAGE_SIZE);
  std::size_t total = (pages > 0 && pageSize > 0)
      ? std::size_t(pages) * std::size_t(pageSize) : 0;
  std::size_t budget = total / 8;
  const std::size_t lo = 96ull * 1024 * 1024;
  const std::size_t hi = 640ull * 1024 * 1024;
  if (budget < lo) budget = lo;
  if (budget > hi) budget = hi;
  return budget;
}

// Build the resident scene mesh ONCE (whole map if it fits the
// device budget) and hand it to the renderer. Textures are
// procedural per declared name (cached by key across builds).
void rebuildSceneMesh(Host& h) {
  gv::session::DrawList dl =
      h.session.drawListResident(residentBudgetBytes());
  h.resident_all = dl.culledByArea == 0;
  h.resident_boxes = dl.boxes.size();
  h.resident_total = dl.totalBoxes;
  h.resident_radius = 0;
  gv::Vec3 pos = h.session.playerPos();
  for (const auto& b : dl.boxes) {
    float d = std::hypot(b.center.x - pos.x, b.center.z - pos.z);
    if (d > h.resident_radius) h.resident_radius = d;
  }
  gv::render::SceneMesh mesh =
      gv::render::buildSceneMesh(gv::render::renderBoxes(dl));
  std::vector<gv::render::TextureImage> textures;
  std::set<std::string> seenTex;
  for (const auto& batch : mesh.batches) {
    if (!seenTex.insert(batch.textureKey).second) continue;
    auto it = h.tex_cache.find(batch.textureKey);
    if (it == h.tex_cache.end())
      it = h.tex_cache
               .emplace(batch.textureKey,
                        Host::TexCacheEntry{
                            gv::render::proceduralTexture(batch.textureKey),
                            0})
               .first;
    it->second.last_use = ++h.tex_cache_clock;
    textures.push_back(it->second.image);
  }
  // Evict least-recently-used entries beyond the budget (never an
  // entry the resident mesh just used). Procedural textures are
  // 128x128 RGBA = 64 KiB, so 128 entries ~= 8 MiB of CPU copies;
  // the renderer keeps its own GPU copies of the live set.
  constexpr std::size_t kTexCacheMaxEntries = 128;
  while (h.tex_cache.size() > kTexCacheMaxEntries) {
    auto victim = h.tex_cache.end();
    for (auto it = h.tex_cache.begin(); it != h.tex_cache.end(); ++it) {
      if (seenTex.count(it->first)) continue;
      if (victim == h.tex_cache.end() ||
          it->second.last_use < victim->second.last_use)
        victim = it;
    }
    if (victim == h.tex_cache.end()) break;  // live set alone is bigger
    h.tex_cache.erase(victim);
  }
  h.renderer.setSceneMesh(std::move(mesh), std::move(textures));
  h.mesh_center = pos;
}

void refreshCharacterRender(Host& h) {
  if (!h.character_mesh.ok) return;
  gv::render::TextureImage atlas =
      h.atlas_is_real ? h.character_atlas
                      : gv::render::fallbackCharacterAtlas();
  h.renderer.setCharacter(h.character_mesh, std::move(atlas),
                          h.atlas_is_real);
}

std::string savePath(const Host& h) { return h.package_path + ".gvsave"; }

void writeSave(Host& h) {
  if (!h.kernel.present() || h.package_path.empty()) return;
  gv::runtime::SaveResult saved = gv::runtime::serializeSave(h.kernel);
  if (!saved.ok) {
    h.save_status = "save failed: " + saved.error;
    return;
  }
  // Atomic publish: write to a sibling temp file, flush/close, then
  // rename over the save. A kill mid-write leaves the previous save
  // intact instead of a torn file restoreSave must reject.
  const std::string path = savePath(h);
  const std::string tmp = path + ".tmp";
  {
    std::ofstream out(tmp, std::ios::binary | std::ios::trunc);
    if (!out) {
      h.save_status = "save failed: cannot write " + tmp;
      return;
    }
    out.write(reinterpret_cast<const char*>(saved.bytes.data()),
              std::streamsize(saved.bytes.size()));
    out.flush();
    if (!out) {
      h.save_status = "save failed: short write";
      out.close();
      std::remove(tmp.c_str());
      return;
    }
  }  // close before rename
  if (std::rename(tmp.c_str(), path.c_str()) != 0) {
    h.save_status = "save failed: rename over " + path;
    std::remove(tmp.c_str());
    return;
  }
  h.save_status = "save written (" +
                  std::to_string(saved.bytes.size()) + " B, local)";
}

void readSave(Host& h) {
  std::ifstream in(savePath(h), std::ios::binary | std::ios::ate);
  if (!in) {
    h.save_status = "save: none found (fresh start)";
    return;
  }
  // Size cap before allocating: a corrupt/hostile save file must not
  // be slurped whole into RAM. serializeSave never exceeds
  // kMaxSaveBytes, so anything larger is not one of ours.
  std::streamoff size = in.tellg();
  if (size < 0 ||
      std::size_t(size) > gv::runtime::kMaxSaveBytes) {
    h.save_status = "save rejected: size " +
                    std::to_string((long long)size) + " out of bounds";
    return;
  }
  std::vector<std::uint8_t> bytes;
  bytes.resize(std::size_t(size));
  in.seekg(0);
  if (size > 0 &&
      !in.read(reinterpret_cast<char*>(bytes.data()), size)) {
    h.save_status = "save rejected: short read";
    return;
  }
  gv::runtime::SaveResult restored =
      gv::runtime::restoreSave(h.kernel, bytes);
  h.save_status = restored.ok
                      ? "save restored (" +
                            std::to_string(restored.restoredFields) +
                            " fields, local)"
                      : "save rejected: " + restored.error;
}

// Cheap identity for a package file: size + mtime + FNV-1a over the
// first/last 64 KiB (full hash of a multi-MB package on every launch
// re-register would reintroduce the UI-thread cost the skip exists
// to avoid; head+tail covers header/manifest and appended payload).
// Returns false when the file cannot be stat'ed/read.
bool packageFingerprint(const std::string& path, std::uint64_t& out) {
  struct stat st {};
  if (::stat(path.c_str(), &st) != 0 || st.st_size <= 0) return false;
  std::ifstream in(path, std::ios::binary);
  if (!in) return false;
  std::uint64_t hash = 1469598103934665603ull;
  auto mix = [&hash](const void* data, std::size_t n) {
    const auto* bytes = static_cast<const std::uint8_t*>(data);
    for (std::size_t i = 0; i < n; ++i) {
      hash ^= bytes[i];
      hash *= 1099511628211ull;
    }
  };
  mix(&st.st_size, sizeof(st.st_size));
  mix(&st.st_mtime, sizeof(st.st_mtime));
#if defined(__linux__)
  mix(&st.st_mtim.tv_nsec, sizeof(st.st_mtim.tv_nsec));
#endif
  constexpr std::streamoff kSample = 64 * 1024;
  std::vector<char> buf;
  buf.resize(std::size_t(kSample));
  std::streamoff head = std::min<std::streamoff>(st.st_size, kSample);
  if (!in.read(buf.data(), head)) return false;
  mix(buf.data(), std::size_t(head));
  if (st.st_size > kSample) {
    in.seekg(st.st_size - kSample);
    if (!in.read(buf.data(), kSample)) return false;
    mix(buf.data(), std::size_t(kSample));
  }
  out = hash;
  return true;
}

Host& host() {
  static Host instance;
  return instance;
}

std::string toString(JNIEnv* env, jstring value) {
  if (value == nullptr) return {};
  const char* chars = env->GetStringUTFChars(value, nullptr);
  if (chars == nullptr) return {};
  std::string result(chars);
  env->ReleaseStringUTFChars(value, chars);
  return result;
}

// Every string handed to ART must be valid modified UTF-8 or
// NewStringUTF aborts the process; game-declared text flows here.
jstring newString(JNIEnv* env, const std::string& value) {
  return env->NewStringUTF(
      gv::host::crash::sanitizeModifiedUtf8(value).c_str());
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeSetCrashLogPath(
    JNIEnv* env, jclass, jstring path) {
  gv::host::crash::setLogPath(toString(env, path));
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeSetPipelineCachePath(
    JNIEnv* env, jclass, jstring path) {
  std::string cache_path = toString(env, path);  // JNI convert pre-lock
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.renderer.setPipelineCachePath(std::move(cache_path));
}

JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeVersion(JNIEnv* env,
                                                                jclass) {
  return newString(env,
      "gv-native-host 0.4.0 (session + runtime kernel + textured "
      "Vulkan scene + GPU/CPU-skinned character; device test pending)");
}

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeLaunchGame(
    JNIEnv* env, jclass, jstring package_path, jstring entry_scene,
    jstring character_type) {
  std::string path = toString(env, package_path);
  std::string scene = toString(env, entry_scene);
  std::string character = toString(env, character_type);
  // Platform rule: exactly two protected default characters.
  if (character != "boy" && character != "girl") {
    GV_LOGE("launch rejected: unknown character '%s'", character.c_str());
    return JNI_FALSE;
  }
  // Fingerprint (stat + head/tail sample) before locking: file IO
  // must not extend the host critical section.
  std::uint64_t fingerprint = 0;
  const bool have_fingerprint =
      !path.empty() && packageFingerprint(path, fingerprint);
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  // AppState.playGame registers the launch, then GameActivity.onCreate
  // re-registers from intent extras (process-death restore). Loading
  // the same package twice re-parses the scene + rebuilds the mesh on
  // the UI thread for nothing; skip when it is already the live
  // session. A different package/character still reloads, and after
  // onDestroy (session stopped) the same package loads again.
  if (!path.empty() && h.session.started() && h.package_path == path &&
      h.entry_scene == scene && h.character == character &&
      have_fingerprint && h.package_fingerprint_valid &&
      h.package_fingerprint == fingerprint) {
    GV_LOGI("launch already loaded: %s", path.c_str());
    return JNI_TRUE;
  }
  // Same path but changed bytes (game update overwrote the file):
  // fall through and reload instead of playing the stale session.
  h.package_fingerprint = fingerprint;
  h.package_fingerprint_valid = have_fingerprint;
  h.tex_cache.clear();  // new package: drop previous game's textures
  h.package_path = path;
  h.entry_scene = scene;
  h.character = character;
  h.remote_players.clear();  // new session: no stale room avatars
  if (path.empty()) {
    // Settings native-host test entry: no package, no session.
    h.session.stop();
    GV_LOGI("launch registered: host test character=%s", character.c_str());
    return JNI_TRUE;
  }
  // Real package: the download manager already hash-verified it
  // against the server contentHash. Load it into the session now --
  // an unloadable package rejects the launch instead of opening a
  // host that pretends the game started.
  std::ifstream in(path, std::ios::binary | std::ios::ate);
  if (!in) {
    GV_LOGE("launch rejected: package not readable: %s", path.c_str());
    return JNI_FALSE;
  }
  std::streamoff size = in.tellg();
  if (size <= 0 || std::size_t(size) > gv::gvpkg::kMaxContainerBytes) {
    GV_LOGE("launch rejected: package size %lld out of bounds",
            (long long)size);
    return JNI_FALSE;
  }
  std::vector<std::uint8_t> bytes;
  bytes.resize(std::size_t(size));
  in.seekg(0);
  if (!in.read(reinterpret_cast<char*>(bytes.data()), size)) {
    GV_LOGE("launch rejected: short read on %s", path.c_str());
    return JNI_FALSE;
  }
  gv::session::CharacterKind kind;
  gv::session::parseCharacterKind(character, kind);  // validated above
  gv::host::crash::breadcrumb("launchGame: loadPackageScene");
  gv::session::PackageScene package =
      gv::session::loadPackageScene(bytes, scene);
  if (!package.ok) {
    GV_LOGE("launch rejected: %s", package.error.c_str());
    h.session.stop();
    return JNI_FALSE;
  }
  std::string scene_json = package.sceneJson;
  if (!h.session.start(std::move(package), kind)) {
    GV_LOGE("launch rejected: session start failed");
    return JNI_FALSE;
  }
  std::string kernel_error;
  if (h.kernel.loadFromSceneJson(scene_json, kernel_error)) {
    h.kernel_status = h.kernel.present()
                          ? "kernel: declared runtime loaded"
                          : "kernel: no runtime declaration";
    if (h.kernel.present() && h.kernel.saveEnabled()) readSave(h);
  } else {
    h.kernel_status = "kernel failed: " + kernel_error;
  }
  gv::host::crash::breadcrumb("launchGame: rebuildSceneMesh");
  rebuildSceneMesh(h);
  refreshCharacterRender(h);
  gv::host::crash::breadcrumb("launchGame: loaded, opening host");
  GV_LOGI("launch loaded: %s | %s", h.session.statusLine().c_str(),
          h.kernel_status.c_str());
  return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeVerifyPackage(
    JNIEnv* env, jclass, jstring package_path) {
  std::string path = toString(env, package_path);
  std::ifstream in(path, std::ios::binary | std::ios::ate);
  if (!in) {
    GV_LOGE("verifyPackage: cannot open %s", path.c_str());
    return JNI_FALSE;
  }
  std::streamoff size = in.tellg();
  if (size <= 0 ||
      std::size_t(size) > gv::gvpkg::kMaxContainerBytes) {
    GV_LOGE("verifyPackage: size %lld out of bounds", (long long)size);
    return JNI_FALSE;
  }
  std::vector<std::uint8_t> bytes;
  bytes.resize(std::size_t(size));
  in.seekg(0);
  if (!in.read(reinterpret_cast<char*>(bytes.data()), size)) {
    GV_LOGE("verifyPackage: short read on %s", path.c_str());
    return JNI_FALSE;
  }
  gv::gvpkg::Package package = gv::gvpkg::parse(bytes);
  if (!package.ok)
    GV_LOGE("verifyPackage: %s", package.error.c_str());
  return package.ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeVulkanAvailable(
    JNIEnv*, jclass) {
#if defined(GV_HAS_VULKAN) && GV_HAS_VULKAN
  // Probe via dlopen so the answer reflects the device, not the build:
  // libvulkan present + vkEnumerateInstanceVersion callable. The
  // renderer itself links the NDK libvulkan stub (loader present on
  // API 24+; instance creation fails honestly without a driver).
  void* library = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
  if (library == nullptr) return JNI_FALSE;
  using EnumerateInstanceVersion = int (*)(std::uint32_t*);
  auto enumerate = reinterpret_cast<EnumerateInstanceVersion>(
      dlsym(library, "vkEnumerateInstanceVersion"));
  std::uint32_t version = 0;
  // vkEnumerateInstanceVersion is Vulkan 1.1; a 1.0-only loader can
  // still run this renderer, so fall back to vkCreateInstance
  // presence instead of reporting unavailable.
  bool ok = enumerate != nullptr
                ? enumerate(&version) == 0 /*VK_SUCCESS*/
                : dlsym(library, "vkCreateInstance") != nullptr;
  dlclose(library);
  return ok ? JNI_TRUE : JNI_FALSE;
#else
  return JNI_FALSE;
#endif
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeOnPause(JNIEnv*,
                                                                jclass) {
  host().paused.store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeOnResume(JNIEnv*,
                                                                 jclass) {
  host().paused.store(false, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeOnDestroy(JNIEnv*,
                                                                  jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.voice.leave();
  h.remote_players.clear();
  if (h.session.started() && h.kernel.saveEnabled()) writeSave(h);
  h.session.stop();
  h.renderer.clearSceneMesh();
  h.audio.close();
  h.renderer.shutdown();
  h.input.reset();
  h.package_path.clear();
  h.entry_scene.clear();
  h.character.clear();
  h.package_fingerprint = 0;
  h.package_fingerprint_valid = false;
  h.tex_cache.clear();
  GV_LOGI("native host destroyed");
}

// ---- surface / rendering ---------------------------------------------

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeAttachSurface(
    JNIEnv* env, jclass, jobject surface) {
  if (surface == nullptr) return JNI_FALSE;
  ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
  if (window == nullptr) {
    GV_LOGE("ANativeWindow_fromSurface returned null");
    return JNI_FALSE;
  }
  Host& h = host();
  bool ready;
  {
    std::lock_guard<std::mutex> lock(h.mutex);
    ready = h.renderer.attach(window);  // renderer takes its own ref
  }
  ANativeWindow_release(window);
  return ready ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeDetachSurface(
    JNIEnv*, jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.renderer.detach();
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeSurfaceChanged(
    JNIEnv*, jclass, jint width, jint height) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.renderer.resize(width, height);
}

JNIEXPORT jint JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeRenderFrame(
    JNIEnv*, jclass, jfloat dt_seconds) {
  // Validate dt once at the boundary: NaN/Inf/negative become 0, a
  // hitch is capped. Session/kernel/renderer clamp further to their
  // own maxima; nothing downstream ever sees a non-finite dt.
  if (!std::isfinite(dt_seconds) || dt_seconds < 0.f) dt_seconds = 0.f;
  if (dt_seconds > 0.25f) dt_seconds = 0.25f;
  Host& h = host();
  if (h.paused.load(std::memory_order_relaxed))
    return gv::host::VulkanRenderer::kDrawNotReady;
  std::lock_guard<std::mutex> lock(h.mutex);
  if (!h.session.started()) {
    return h.renderer.drawFrame(dt_seconds, h.input);
  }
  gv::session::ControlState c = h.controls;
  std::uint32_t buttons = h.input.buttons();
  if (buttons & std::uint32_t(gv::host::PadButton::A)) c.jump = true;
  if (buttons & std::uint32_t(gv::host::PadButton::X)) c.context = true;
  h.session.tick(c, dt_seconds);
  h.controls.cameraDX = 0;
  h.controls.cameraDY = 0;

  // Runtime kernel: declared logic over session state.
  gv::Vec3 player = h.session.playerPos();
  h.kernel.tick(dt_seconds,
                gv::runtime::Vec3{player.x, player.y, player.z},
                h.session.firedActions());
  h.kernel.drainEffectsInto(h.effects_scratch);
  for (const gv::runtime::KernelEffect& e : h.effects_scratch) {
    switch (e.kind) {
      case gv::runtime::KernelEffect::Kind::Message:
        h.last_message = e.text;
        break;
      case gv::runtime::KernelEffect::Kind::Teleport:
        if (e.hasPosition)
          h.session.teleport({e.position.x, e.position.y, e.position.z});
        break;
      case gv::runtime::KernelEffect::Kind::SaveRequested:
        writeSave(h);
        break;
      case gv::runtime::KernelEffect::Kind::Win:
      case gv::runtime::KernelEffect::Kind::Lose:
        h.last_message = e.text;
        if (h.kernel.saveEnabled()) writeSave(h);
        break;
      default:
        // Sound/VFX/dialogue/spawn/animation/damage-entity effects
        // have no native presentation layer yet; they are counted
        // in kernel status rather than faked.
        break;
    }
  }

  // Resident map: no streaming churn. Whole map resident -> never
  // rebuild. Only if the map exceeded the device budget and the
  // player leaves the resident area do we re-resident around the
  // new position (rare, not per-48m).
  gv::Vec3 pos = h.session.playerPos();
  if (!h.resident_all && h.renderer.hasSceneMesh()) {
    float moved = std::hypot(pos.x - h.mesh_center.x,
                             pos.z - h.mesh_center.z);
    if (moved > std::max(64.f, h.resident_radius * 0.75f))
      rebuildSceneMesh(h);
  }

  gv::host::VulkanRenderer::SceneFrame frame;
  float aspect = h.renderer.aspectRatio();
  frame.viewProj = gv::render::cameraViewProj(
      h.session.camera(), aspect, h.session.sceneExtentRadius());
  gv::Vec3 cam = h.session.camera().position();
  frame.camPos[0] = cam.x;
  frame.camPos[1] = cam.y;
  frame.camPos[2] = cam.z;
  const gv::Color& sky = h.session.package().scene.sky;
  frame.skyColor[0] = sky.r / 255.f;
  frame.skyColor[1] = sky.g / 255.f;
  frame.skyColor[2] = sky.b / 255.f;
  frame.skyColor[3] = 1.f;
  frame.fogDistance = h.session.package().scene.fog;

  // Protected character pose -> GPU bones or CPU-skinned vertices.
  auto& packed = h.packed_scratch;
  if (h.character_asset.ok && h.character_mesh.ok) {
    auto& bones = h.bones_scratch;
    if (h.character_asset.samplePose(h.session.pose(),
                                     float(h.session.animTime()),
                                     h.session.prevPose(),
                                     h.session.poseBlend(), bones,
                                     h.session.speed(),
                                     h.session.jumpAnim())) {
      frame.hasCharacter = true;
      frame.charYaw = h.session.facingYaw();
      gv::render::Mat4 model =
          gv::render::characterModel(pos, frame.charYaw,
                                     h.session.characterScale());
      frame.charMvp = gv::render::multiply(frame.viewProj, model);
      float dist = std::hypot(pos.x - cam.x, pos.z - cam.z);
      frame.charFog = frame.fogDistance > 0
                          ? std::min(1.f, dist * dist /
                                              (frame.fogDistance *
                                               frame.fogDistance))
                          : 0.f;
      bool gpu = gv::render::chooseSkinningPath(
                     h.renderer.state() ==
                         gv::host::VulkanRenderer::State::Ready,
                     h.character_mesh.joints) ==
                 gv::render::SkinningPath::Gpu;
      if (gpu && gv::render::packBones(bones, packed)) {
        frame.gpuSkinning = true;
        frame.bones = &packed;
      } else if (gv::render::cpuSkin(h.character_mesh, bones, model,
                                     h.cpu_char_vertices)) {
        frame.gpuSkinning = false;
        frame.cpuCharVertices = &h.cpu_char_vertices;
        frame.cpuCharIndices = &h.character_mesh.indices;
      } else {
        frame.hasCharacter = false;
      }
    }
  }
  // Remote players: CPU-skin one copy of the protected mesh per
  // snapshot entry, appended into a single world-space draw. Pose
  // comes from the replicated state byte; a per-slot phase offset
  // keeps walk/run cycles from marching in sync.
  h.remote_vertices.clear();
  h.remote_indices.clear();
  if (h.character_asset.ok && h.character_mesh.ok &&
      !h.remote_players.empty()) {
    int appended = 0;
    for (const Host::RemotePlayer& remote : h.remote_players) {
      gv::session::Pose pose = remotePose(remote.state);
      auto& bones = h.remote_bones_scratch;
      float phase = float(h.session.animTime()) + remote.slot * 0.37f;
      gv::session::JumpAnim rj;
      rj.airborne = pose == gv::session::Pose::Jump;
      rj.airTime = 0.3f; rj.vy = 0.f;  // apex tuck for remote jump
      if (!h.character_asset.samplePose(pose, phase, pose, 1.f, bones,
                                        -1.f, rj))
        continue;
      gv::render::Mat4 model = gv::render::characterModel(
          {remote.x, remote.y, remote.z}, remote.yaw);
      if (gv::render::cpuSkinAppend(h.character_mesh, bones, model,
                                    h.remote_vertices,
                                    h.remote_indices, h.skin_scratch))
        appended++;
    }
    if (appended > 0) {
      frame.remoteVertices = &h.remote_vertices;
      frame.remoteIndices = &h.remote_indices;
      frame.remoteCount = appended;
    }
  }
  int result = h.renderer.drawSceneFrame(frame);
  if (result == gv::host::VulkanRenderer::kDrawNotReady)
    result = h.renderer.drawFrame(dt_seconds, h.input);
  return result;
}

JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeRendererStatus(
    JNIEnv* env, jclass) {
  Host& h = host();
  // try_lock, never block: CrashCapture may call this from a crash
  // handler while the crashing thread holds h.mutex. On contention
  // return the last sampled snapshot instead of deadlocking.
  std::unique_lock<std::mutex> lock(h.mutex, std::try_to_lock);
  if (!lock.owns_lock()) {
    std::lock_guard<std::mutex> snap(h.snapshot_mutex);
    return newString(env, h.renderer_status_snapshot +
                              " | (status snapshot: host busy)");
  }
  std::string status = h.renderer.status();
  if (h.session.started() && !h.renderer.hasSceneMesh())
    status += " | scene loaded, mesh not built yet";
  {
    std::lock_guard<std::mutex> snap(h.snapshot_mutex);
    h.renderer_status_snapshot = status;
  }
  return newString(env, status);
}

// ---- input -------------------------------------------------------------

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeOnTouch(
    JNIEnv*, jclass, jint action, jint pointer_id, jfloat x, jfloat y,
    jfloat pressure, jlong /*event_time_ms*/) {
  host().input.onTouch(action, pointer_id, x, y, pressure);
}

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeOnKey(
    JNIEnv*, jclass, jint key_code, jint action, jint /*repeat_count*/) {
  Host& h = host();
  std::uint32_t changed = h.input.onKey(key_code, action);
  if (changed == 0) return JNI_FALSE;
  // Audible proof the gamepad path reaches native code.
  if (changed == std::uint32_t(gv::host::PadButton::A) &&
      action == gv::host::kKeyDown)
    h.audio.playTone(660.f, 150, 0.25f);
  return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeOnAxis(
    JNIEnv*, jclass, jint axis_index, jfloat value) {
  host().input.onAxis(axis_index, value);
}

JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeInputStatus(
    JNIEnv* env, jclass) {
  const gv::host::InputState& input = host().input;
  char buffer[192];
  std::snprintf(buffer, sizeof(buffer),
                "input: touches %d at %.2f,%.2f (events %llu), "
                "buttons 0x%04x (key events %llu)",
                input.touchCount(), double(input.touchX()),
                double(input.touchY()),
                (unsigned long long)input.touchEvents(), input.buttons(),
                (unsigned long long)input.keyEvents());
  return newString(env, buffer);
}

// ---- audio -------------------------------------------------------------

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeAudioStart(JNIEnv*,
                                                                   jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  gv::audio::SampleFormat format{};
  format.sample_rate = 48000;
  format.channels = 2;
  format.bits_per_sample = 32;
  format.is_float = true;
  return h.audio.open(format) == gv::audio::Status::Ok ? JNI_TRUE
                                                       : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeAudioStop(JNIEnv*,
                                                                  jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.audio.close();
}

JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeAudioStatus(
    JNIEnv* env, jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  return newString(env, h.audio.status());
}

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativePlayTone(
    JNIEnv*, jclass, jfloat frequency_hz, jint duration_ms, jfloat gain) {
  return host().audio.playTone(frequency_hz, duration_ms, gain) ? JNI_TRUE
                                                                : JNI_FALSE;
}


// ---- game session / HUD / voice ---------------------------------------
// Control button bits, mirrored in NativeRuntime.kt.
inline constexpr int kBtnJump = 1, kBtnRun = 2, kBtnSit = 4, kBtnLie = 8,
                     kBtnContext = 16;

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeSetControls(
    JNIEnv*, jclass, jfloat joystick_x, jfloat joystick_y,
    jfloat camera_dx, jfloat camera_dy, jint buttons) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.controls.joystickX = joystick_x;
  h.controls.joystickY = joystick_y;
  h.controls.cameraDX += camera_dx;  // accumulated until next tick
  h.controls.cameraDY += camera_dy;
  h.controls.jump = (buttons & kBtnJump) != 0;
  h.controls.run = (buttons & kBtnRun) != 0;
  h.controls.sit = (buttons & kBtnSit) != 0;
  h.controls.lie = (buttons & kBtnLie) != 0;
  h.controls.context = (buttons & kBtnContext) != 0;
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeSetSettings(
    JNIEnv*, jclass, jint quality_tier, jfloat camera_percent,
    jfloat sensitivity, jboolean follow, jboolean voice_enabled,
    jboolean invert_camera) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  gv::session::QualitySettings q;
  q.tier = quality_tier <= 0   ? gv::session::QualitySettings::Tier::Low
           : quality_tier == 1 ? gv::session::QualitySettings::Tier::Medium
           : quality_tier == 2 ? gv::session::QualitySettings::Tier::High
                               : gv::session::QualitySettings::Tier::Ultra;
  h.session.setQuality(q);
  h.session.setCameraZoomPercent(camera_percent);
  h.session.setCameraSensitivity(sensitivity);
  h.session.setCameraFollow(follow == JNI_TRUE);
  h.session.setInvertCamera(invert_camera == JNI_TRUE);
  h.voice.setEnabled(voice_enabled == JNI_TRUE);
}

JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeSessionStatus(
    JNIEnv* env, jclass) {
  Host& h = host();
  // Same anti-deadlock contract as nativeRendererStatus (crash path).
  std::unique_lock<std::mutex> lock(h.mutex, std::try_to_lock);
  if (!lock.owns_lock()) {
    std::lock_guard<std::mutex> snap(h.snapshot_mutex);
    return newString(env, h.session_status_snapshot +
                              " | (status snapshot: host busy)");
  }
  std::string status = h.session.statusLine();
  if (h.session.started()) {
    char buf[224];
    std::snprintf(buf, sizeof(buf),
                  " | resident %zu/%zu boxes | "
                  "remotes %zu | %s",
                  h.resident_boxes, h.resident_total,
                  h.remote_players.size(),
                  h.character_asset_status.c_str());
    status += buf;
    status += " | " + h.kernel_status + " | " + h.save_status;
    if (!h.last_message.empty()) status += " | msg: " + h.last_message;
  }
  {
    std::lock_guard<std::mutex> snap(h.snapshot_mutex);
    h.session_status_snapshot = status;
  }
  return newString(env, status);
}

JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativePlayerPosition(JNIEnv* env, jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  gv::Vec3 p = h.session.started() ? h.session.playerPos() : gv::Vec3{};
  // "x,y,z,facingYaw" -- yaw feeds room movement replication (rot).
  const float yaw = h.session.started() ? h.session.facingYaw() : 0.f;
  char buf[160];
  std::snprintf(buf, sizeof(buf), "%.3f,%.3f,%.3f,%.4f", p.x, p.y, p.z, yaw);
  return newString(env, buf);
}

// Remote players from room snapshots, packed by Kotlin as stride-6
// floats [slot, x, y, z, yaw, state] per player (state = RoomProtocol
// STATE_* byte). Replaces the stored set wholesale; empty clears.
// Malformed input (length not a multiple of 6) is dropped, entries
// with non-finite pose or an out-of-range slot are skipped, and the
// set is capped at the platform max lobby size (50).
JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeSetRemotePlayers(
    JNIEnv* env, jclass, jfloatArray packed) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  if (packed == nullptr) {
    h.remote_players.clear();
    return;
  }
  jsize len = env->GetArrayLength(packed);
  if (len < 0 || len % 6 != 0) {
    GV_LOGE("setRemotePlayers: length %d not a multiple of 6", int(len));
    return;
  }
  std::vector<float> values;
  values.resize(std::size_t(len));
  if (len > 0)
    env->GetFloatArrayRegion(packed, 0, len, values.data());
  std::vector<Host::RemotePlayer> players;
  for (jsize i = 0; i + 6 <= len && players.size() < 50; i += 6) {
    Host::RemotePlayer player;
    player.slot = int(values[std::size_t(i)]);
    player.x = values[std::size_t(i) + 1];
    player.y = values[std::size_t(i) + 2];
    player.z = values[std::size_t(i) + 3];
    player.yaw = values[std::size_t(i) + 4];
    player.state = int(values[std::size_t(i) + 5]);
    if (player.slot < 0 || player.slot > 255 ||
        !std::isfinite(player.x) || !std::isfinite(player.y) ||
        !std::isfinite(player.z) || !std::isfinite(player.yaw))
      continue;
    if (player.state < 0 || player.state > 5) player.state = 0;
    bool replaced = false;
    for (auto& existing : players)
      if (existing.slot == player.slot) {
        existing = player;
        replaced = true;
      }
    if (!replaced) players.push_back(player);
  }
  h.remote_players = std::move(players);
}

// JSON string escaping for game-declared text (ids/labels/icons are
// developer-controlled and may contain quotes, backslashes, control
// characters or long strings; unescaped interpolation produced
// invalid JSON the Kotlin parser then dropped).
static std::string jsonEscape(const std::string& in) {
  std::string out;
  out.reserve(in.size() + 8);
  for (unsigned char c : in) {
    switch (c) {
      case '"': out += "\\\""; break;
      case '\\': out += "\\\\"; break;
      case '\b': out += "\\b"; break;
      case '\f': out += "\\f"; break;
      case '\n': out += "\\n"; break;
      case '\r': out += "\\r"; break;
      case '\t': out += "\\t"; break;
      default:
        if (c < 0x20) {
          char esc[8];
          std::snprintf(esc, sizeof(esc), "\\u%04x", c);
          out += esc;
        } else {
          out += char(c);  // UTF-8 bytes pass through
        }
    }
  }
  return out;
}

// JSON number: %.3f of a non-finite double would emit inf/nan, which
// is not JSON. Clamp to 0 instead.
static std::string jsonNumber(double v) {
  if (!std::isfinite(v)) v = 0;
  char buf[40];
  std::snprintf(buf, sizeof(buf), "%.3f", v);
  return buf;
}

// Declared HUD elements with host-resolved values, as a JSON array
// string for the Kotlin HUD: [{id,kind,label,anchor,value,max}].
// vars.* / player.health etc. resolve from the runtime kernel.
JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeHudJson(JNIEnv* env,
                                                                jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  std::string out = "[";
  if (h.session.started()) {
    std::map<std::string, double> vars = h.kernel.varsForHud();
    bool first = true;
    for (const auto& el : h.session.decl().hud) {
      if (!first) out += ",";
      first = false;
      out += "{\"id\":\"" + jsonEscape(el.id) +
             "\",\"kind\":\"" + jsonEscape(el.kind) +
             "\",\"label\":\"" + jsonEscape(el.label) +
             "\",\"anchor\":\"" + jsonEscape(el.anchor) +
             "\",\"value\":" +
             jsonNumber(h.session.hudValue(el, vars)) +
             ",\"max\":" + jsonNumber(h.session.hudMax(el, vars)) +
             ",\"action\":\"" + jsonEscape(el.action) +
             "\",\"icon\":\"" + jsonEscape(el.icon) +
             "\",\"key\":\"" + jsonEscape(el.key) + "\"}";
    }
  }
  out += "]";
  return newString(env, out);
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativePressHudButton(
    JNIEnv* env, jclass, jstring id) {
  if (id == nullptr) return;
  const char* chars = env->GetStringUTFChars(id, nullptr);
  if (chars == nullptr) return;
  std::string value(chars);
  env->ReleaseStringUTFChars(id, chars);
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  if (h.session.started()) h.session.pressHudButton(value);
}

// Declared context-action label (game-declared icon/label rule), or
// empty when the game declares no context action.
JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeContextLabel(
    JNIEnv* env, jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  std::string label;
  if (h.session.started())
    for (const auto& a : h.session.decl().inputActions)
      if (a.control == "context" && !a.label.empty()) label = a.label;
  return newString(env, label);
}

// Bundled protected character asset bytes (Kotlin reads them from
// APK assets; packages can never supply this). Parsed + pose-sampled
// here so the renderer increment consumes a proven input.
JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeLoadCharacter(
    JNIEnv* env, jclass, jbyteArray bytes) {
  if (bytes == nullptr) return JNI_FALSE;
  jsize len = env->GetArrayLength(bytes);
  if (len <= 0 || len > 16 * 1024 * 1024) return JNI_FALSE;
  std::vector<std::uint8_t> data(static_cast<std::size_t>(len));
  env->GetByteArrayRegion(bytes, 0, len,
                          reinterpret_cast<jbyte*>(data.data()));
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.character_asset = gv::session::GvChar::parse(data);
  if (!h.character_asset.ok) {
    h.character_asset_status =
        "character asset failed: " + h.character_asset.error;
    GV_LOGE("%s", h.character_asset_status.c_str());
    return JNI_FALSE;
  }
  std::vector<std::array<float, 16>> bones;
  bool posed = h.character_asset.samplePose(
      gv::session::Pose::Idle, 0.f, gv::session::Pose::Idle, 1.f, bones);
  h.character_mesh = gv::render::extractCharacterMesh(h.character_asset);
  refreshCharacterRender(h);
  char buf[224];
  std::snprintf(buf, sizeof(buf),
                "character asset ready (%d verts, %d joints, pose %s, "
                "mesh %s, atlas %s)",
                h.character_asset.verts, h.character_asset.joints,
                posed ? "sampled" : "failed",
                h.character_mesh.ok ? "extracted" : "FAILED",
                h.atlas_is_real ? "real" : "fallback");
  h.character_asset_status = buf;
  GV_LOGI("%s", buf);
  // A parsed asset whose mesh extraction failed renders nothing;
  // reporting success hid that behind a character-less scene.
  return (posed && h.character_mesh.ok) ? JNI_TRUE : JNI_FALSE;
}

// Decoded Boy/Girl atlas (RGBA8) from the shell (Bitmap decode of
// boy/girl-rigged.webp). Platform asset only, like the .gvchar.
JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeLoadCharacterTexture(
    JNIEnv* env, jclass, jbyteArray rgba, jint width, jint height) {
  if (rgba == nullptr || width <= 0 || height <= 0 || width > 4096 ||
      height > 4096)
    return JNI_FALSE;
  jsize len = env->GetArrayLength(rgba);
  if (len != jsize(width) * height * 4) return JNI_FALSE;
  gv::render::TextureImage atlas;
  atlas.key = "character-atlas";
  atlas.width = width;
  atlas.height = height;
  atlas.rgba.resize(std::size_t(len));
  env->GetByteArrayRegion(rgba, 0, len,
                          reinterpret_cast<jbyte*>(atlas.rgba.data()));
  if (!atlas.ok()) return JNI_FALSE;
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.character_atlas = std::move(atlas);
  h.atlas_is_real = true;
  refreshCharacterRender(h);
  GV_LOGI("character atlas loaded (%dx%d)", width, height);
  return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeVoiceJoin(
    JNIEnv* env, jclass, jstring game_id, jstring lobby_id,
    jboolean mic_permission) {
  // Convert JNI strings BEFORE taking the host mutex: GetStringUTFChars
  // can allocate/block in ART and must not extend the critical
  // section every other host call waits on.
  std::string game = toString(env, game_id);
  std::string lobby = toString(env, lobby_id);
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  // No WebRTC transport is bundled in the native host yet, so this
  // fails closed (status line says why) instead of faking voice.
  return h.voice.join(game, lobby, mic_permission == JNI_TRUE)
             ? JNI_TRUE
             : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeVoiceLeave(JNIEnv*,
                                                                   jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.voice.leave();
}

JNIEXPORT jboolean JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeVoiceSetMuted(
    JNIEnv*, jclass, jboolean muted) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  return h.voice.setMuted(muted == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeVoiceSetSpeakerMuted(
    JNIEnv*, jclass, jboolean muted) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  h.voice.setSpeakerMuted(muted == JNI_TRUE);
}

JNIEXPORT jstring JNICALL
Java_com_gameverse_app_nativebridge_NativeRuntime_nativeVoiceStatus(
    JNIEnv* env, jclass) {
  Host& h = host();
  std::lock_guard<std::mutex> lock(h.mutex);
  return newString(env, h.voice.statusLine());
}

}  // extern "C"
