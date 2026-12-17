#!/usr/bin/env node
// Regression guard: SIGSEGV "renderer attach: pipeline" (Mehedi,
// Samsung M12 / Mali, 2026-12-17). attach() created the MVP
// pipeline even though the game scene path never uses it, so a
// driver crash in vkCreateGraphicsPipelines killed the game before
// the scene pipeline was attempted. Also: dynamic viewport/scissor
// with nullptr pViewports/pScissors (spec-ignored, but some Mali
// drivers dereference them), no device-limit pre-flight, and
// pipeline failure surfaced as DRAW_ERROR (error panel over a
// Vulkan-owned surface) instead of the CPU fallback.
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const cpp = readFileSync(join(root,
  "apps/android-kotlin/app/src/main/cpp/vulkan_renderer.cpp"), "utf8");
let failures = 0;
const check = (name, ok) => {
  console.log(`${ok ? "PASS" : "FAIL"} ${name}`);
  if (!ok) failures++;
};
const attach = cpp.slice(cpp.indexOf("bool VulkanRenderer::attach"),
                         cpp.indexOf("void VulkanRenderer::detach"));
check("attach does not create MVP pipeline", !attach.includes("createPipeline("));
check("attach does not create MVP buffers", !attach.includes("createBuffers("));
check("attach still creates swapchain + frame sync",
  attach.includes("createSwapchain(") && attach.includes("createFrameSync("));
const drawFrame = cpp.slice(cpp.indexOf("int VulkanRenderer::drawFrame"),
                            cpp.indexOf("int VulkanRenderer::drawSceneFrame"));
check("drawFrame lazily creates MVP pipeline+buffers",
  drawFrame.includes("createPipeline(error)") &&
  drawFrame.includes("createBuffers(error)"));
check("MVP pipeline failure -> CPU fallback (kDrawUnavailable)",
  drawFrame.includes("enterCpuFallback") &&
  drawFrame.includes("return kDrawUnavailable"));
const scene = cpp.slice(cpp.indexOf("int VulkanRenderer::drawSceneFrame"));
check("scene resize does not recreate MVP pipeline",
  !scene.slice(0, scene.indexOf("createSceneResources"))
        .includes("createPipeline("));
check("scene resource failure -> CPU fallback",
  scene.includes('enterCpuFallback("scene resources: "'));
check("enterCpuFallback releases surface + Unavailable",
  cpp.includes("void VulkanRenderer::enterCpuFallback") &&
  cpp.includes("state_ = State::Unavailable"));
check("non-null pViewports in both pipeline builders",
  (cpp.match(/pViewports = &pipeline_viewport/g) || []).length === 2);
check("non-null pScissors in both pipeline builders",
  (cpp.match(/pScissors = &pipeline_scissor/g) || []).length === 2);
check("device-limit pre-flight guard present",
  cpp.includes("pipelineLimitsOk") &&
  cpp.includes("maxPushConstantsSize") &&
  cpp.includes("maxUniformBufferRange"));
check("limits checked in createPipeline + createSceneResources",
  (cpp.match(/pipelineLimitsOk\(im\.physical/g) || []).length === 2);
check("finer breadcrumbs pinpoint exact pipeline call",
  cpp.includes("createPipeline: vkCreateGraphicsPipelines") &&
  cpp.includes("createSceneResources: scene pipeline") &&
  cpp.includes("createSceneResources: skinned pipeline"));
check("no nullptr viewport state remains",
  !/viewportCount = 1;\n\s+viewport_state\.scissorCount/.test(cpp));
check("basePipelineIndex = -1 in both pipelines (zero-init 0 crashes Mali)",
  (cpp.match(/basePipelineIndex = -1/g) || []).length === 2);
check("basePipelineHandle null in both pipelines",
  (cpp.match(/basePipelineHandle = VK_NULL_HANDLE/g) || []).length === 2);
console.log(failures ? `${failures} FAILURES` : "ALL PASS");
process.exit(failures ? 1 : 0);
