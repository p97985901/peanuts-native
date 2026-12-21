#pragma once
#include <cstddef>
#include <cstdint>
#include <cstring>

namespace PeanutsHelper {
struct alignas(8) CoopProbeMailbox {
    uint32_t magic;            // 0x00
    uint32_t version;          // 0x04
    uint32_t probe_enabled;    // 0x08
    float remote_x, remote_y, remote_z, remote_yaw; // 0x0c..0x18
    uint32_t remote_anim;      // 0x1c
    float local_x, local_y, local_z, local_yaw;    // 0x20..0x2c
    uint32_t local_anim;       // 0x30
    uint32_t last_attempt_frame; // 0x34
    uint64_t actor;            // 0x38
    uint64_t handle[2];        // 0x40: state/object pair used by coop.c
    uint32_t state;            // 0x50
    uint32_t status;           // 0x54
    uint32_t error;            // 0x58
    uint32_t frame_counter;    // 0x5c
    uint64_t main_base;        // 0x60
};
static_assert(offsetof(CoopProbeMailbox, magic) == 0x00);
static_assert(offsetof(CoopProbeMailbox, version) == 0x04);
static_assert(offsetof(CoopProbeMailbox, probe_enabled) == 0x08);
static_assert(offsetof(CoopProbeMailbox, remote_x) == 0x0c);
static_assert(offsetof(CoopProbeMailbox, remote_yaw) == 0x18);
static_assert(offsetof(CoopProbeMailbox, remote_anim) == 0x1c);
static_assert(offsetof(CoopProbeMailbox, local_x) == 0x20);
static_assert(offsetof(CoopProbeMailbox, local_yaw) == 0x2c);
static_assert(offsetof(CoopProbeMailbox, local_anim) == 0x30);
static_assert(offsetof(CoopProbeMailbox, last_attempt_frame) == 0x34);
static_assert(offsetof(CoopProbeMailbox, actor) == 0x38);
static_assert(offsetof(CoopProbeMailbox, handle) == 0x40);
static_assert(sizeof(CoopProbeMailbox::handle) == 16);
static_assert(offsetof(CoopProbeMailbox, state) == 0x50);
static_assert(offsetof(CoopProbeMailbox, status) == 0x54);
static_assert(offsetof(CoopProbeMailbox, error) == 0x58);
static_assert(offsetof(CoopProbeMailbox, frame_counter) == 0x5c);
static_assert(offsetof(CoopProbeMailbox, main_base) == 0x60);
static_assert(sizeof(CoopProbeMailbox) == 0x68);
inline constexpr uint32_t CoopProbeMagic = 0x00005052; // 16-bit "RP" magic, directly encodable by MOVZ
inline constexpr uint32_t CoopProbeVersion = 1;
inline constexpr uint32_t CoopProbeDisabled = 0;
inline constexpr uint32_t CoopProbeRunning = 1;
inline constexpr uint32_t CoopProbeSpawned = 2;
inline constexpr uint32_t CoopProbeUpdated = 3;
inline constexpr uint32_t CoopProbeDespawned = 4;
inline constexpr uint32_t CoopProbeError = 5;
inline constexpr uint32_t CoopProbeStatusAnimUnavailable = 0x100;
inline constexpr uint32_t CoopProbeErrNoManager = 1;
inline constexpr uint32_t CoopProbeErrCreate = 2;
inline constexpr uint32_t CoopProbeErrPlace = 3;
inline constexpr uint32_t CoopProbeErrNoLocalPlayer = 4;
inline constexpr uint32_t CoopProbeErrLocalYawUnavailable = 8;
inline constexpr uint32_t CoopProbeErrLocalAnimUnavailable = 16;
inline constexpr uint32_t CoopProbeSpawnRetryFrames = 60;
inline constexpr uint32_t CoopProbeYawLutOffset = 0x100;
inline constexpr uint32_t CoopProbeYawLutEntries = 3600;
inline constexpr float CoopProbeYawLutStepDegrees = 0.1f;
inline bool CoopProbeGateMatches(uint64_t title, const char* build) {
    constexpr char want[] = "277178b7dba1b6d4949a84778d4abc58";
    if (title != 0x0100F2C0115B6000ull || !build || std::strlen(build) < sizeof(want)-1) return false;
    for (size_t i=0; i<sizeof(want)-1; ++i) {
        char c=build[i]; if (c >= 'A' && c <= 'F') c=static_cast<char>(c-'A'+'a');
        if (c != want[i]) return false;
    }
    return true;
}
} // namespace PeanutsHelper
