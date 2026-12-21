#pragma once
#include <cmath>
#include <nlohmann/json.hpp>
#include "coop_probe_mailbox.h"

namespace PeanutsHelper {
struct CoopProbeInput { bool enabled{}; bool has_remote{}; float x{}, y{}, z{}, yaw{}; uint32_t anim{}; };
inline bool ParseCoopProbeInput(const nlohmann::json& root, CoopProbeInput& out) {
    if (!root.is_object() || !root.contains("probe_enabled") || !root["probe_enabled"].is_boolean()) return false;
    out = {}; out.enabled = root["probe_enabled"].get<bool>();
    if (root.contains("remotes") && root["remotes"].is_array() && !root["remotes"].empty() && root["remotes"][0].is_object()) {
        const auto& r = root["remotes"][0];
        out.x = r.value("x", 0.0f); out.y = r.value("y", 0.0f); out.z = r.value("z", 0.0f);
        out.yaw = r.value("yaw", 0.0f); out.anim = r.value("anim", 0u); out.has_remote = true;
    }
    return true;
}
inline void MergeCoopProbeOutput(nlohmann::json& root, const CoopProbeMailbox& m) {
    if (!root.is_object()) root = nlohmann::json::object();
    auto local = root.value("local", nlohmann::json::object()); if (!local.is_object()) local = nlohmann::json::object();
    local["x"] = m.local_x; local["y"] = m.local_y; local["z"] = m.local_z; local["yaw"] = m.local_yaw; local["anim"] = m.local_anim;
    root["local"] = std::move(local); root["probe_status"] = m.status; root["probe_error"] = m.error; root["probe_frame_counter"] = m.frame_counter;
}
} // namespace PeanutsHelper
