#pragma once
#include <cstdint>
#include <vector>
#include "coop_probe_mailbox.h"
#include "coop_probe_stub_words.h"

// ABI evidence transcribed from /tmp/totkdroid-src/runtime/coop.c (spawn_test/create_actor,
// call_game, actor_step, puppet_step, set_transform): create at MAIN+0x599670 uses
// x0=*(u64*)(MAIN+0x3ad7450) actor manager; x1 -> {const char* name}; x2 -> creation
// argument bytes: +0 position[3] floats, +0x0c rotation[3x3] floats, +0x30 scale[3]
// floats, +0x40 pointer MAIN+0x2d027d8, +0x90 byte 3; x3=&handle; w4=1;
// x5-x7=0 and stack arguments at sp+0,+8,+0x10 are zero. Source initializes the
// stack structures below a 16-byte-aligned SP (sp=(old_sp-0x400)&~15), stores the
// name pointer at stack+0x20 and name bytes at +0x200. Placement is
// MAIN+0x89fe48(&handle,1) after (u64*)handle low 16 bits == 3; actor is
// *(u64*)(handle+8), while the placement function return is also retained. Delete
// is MAIN+0x63baa8(actor,0). Player position is 3 floats at actor+0x2b4 and rotation
// rows are floats at actor+0x2c0/+0x2cc/+0x2d8. create_actor initializes the
// rotation row-major as [cos,0,sin; 0,1,0; -sin,0,cos] from yaw degrees and scale
// as (1,1,1). spawn_test's identity matrix is the yaw-zero case. The probe uses a
// 3600-entry 0.1-degree installer LUT for that same yaw formula. Default puppet_actor_name bytes
// are 50 6c 61 79 65 72 00 ("Player\\0").
// TOTKDroid local-player discovery
// tries [[MAIN+0x3ad7528]+0x330], [[MAIN+0x3ada570]+0xa0], then
// [[MAIN+0x3adb2b0]+0x288], validating the Player vtable/name/state.
namespace PeanutsHelper {
inline bool EncodeBranch26(uint64_t site, uint64_t target, uint32_t& word) {
    if ((site | target) & 3u) return false;
    const int64_t d = target >= site ? static_cast<int64_t>(target-site) : -static_cast<int64_t>(site-target);
    if (d < -(1ll<<27) || d > ((1ll<<27)-4)) return false;
    word = 0x14000000u | (static_cast<uint32_t>(d >> 2) & 0x03ffffffu);
    return true;
}
inline bool DecodeBranch26Target(uint64_t site, uint32_t word, uint64_t& target) {
    if ((site & 3u) || (word & 0xfc000000u) != 0x14000000u) return false;
    int64_t imm = word & 0x03ffffffu;
    if (imm & (1ll<<25)) imm |= ~((1ll<<26)-1);
    target = static_cast<uint64_t>(static_cast<int64_t>(site) + imm*4);
    return true;
}
inline bool EncodeProbeAdr(uint64_t pc, uint64_t target, uint32_t& word) {
    const int64_t d = target >= pc ? static_cast<int64_t>(target-pc) : -static_cast<int64_t>(pc-target);
    if (d < -(1<<20) || d >= (1<<20)) return false;
    const uint32_t imm = static_cast<uint32_t>(d) & 0x1fffff;
    word = 0x10000010u | ((imm & 3u) << 29) | ((imm >> 2) << 5); // ADR x16
    return true;
}
inline uint32_t ProbeBCond(size_t from, size_t to, uint32_t cond) {
    const int64_t words = static_cast<int64_t>(to) - static_cast<int64_t>(from);
    return 0x54000000u | ((static_cast<uint32_t>(words) & 0x7ffffu) << 5) | (cond & 15u);
}
inline uint32_t ProbeCbzW17(size_t from, size_t to) {
    const int64_t words = static_cast<int64_t>(to) - static_cast<int64_t>(from);
    return 0x34000011u | ((static_cast<uint32_t>(words) & 0x7ffffu) << 5);
}
inline std::vector<uint32_t> BuildCoopProbeStub(uint64_t stub, uint64_t mailbox, uint64_t original_target) {
    std::vector<uint32_t> w(CoopProbeStubWords.begin(), CoopProbeStubWords.end());
    for (const size_t i : CoopProbeAdrWords)
        if (!EncodeProbeAdr(stub + i * 4, mailbox, w[i])) return {};
    uint32_t branch{};
    if (!EncodeBranch26(stub + CoopProbeFinalBranchWord * 4, original_target, branch)) return {};
    w[CoopProbeFinalBranchWord] = branch;
    return w;
}
} // namespace PeanutsHelper
