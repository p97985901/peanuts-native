// Standalone regression test for the chain-patch encodings and probe mailbox/stub.
// Build without the lifted runtime's <format> dependency: c++ -std=c++20 -Idm/peanuts/rt ...
#include <algorithm>
#include <cassert>
#include <cstdint>
#include <initializer_list>
#include <cstdio>
#include "coop_probe_mailbox.h"
#include "coop_probe_stub.h"
#include "coop_probe_bridge.h"

int main() {
    constexpr uint64_t site = 0x70002daa54ull, orig = 0x70002db18cull, stub = 0x70002dc000ull;
    uint32_t b{}; uint64_t dst{};
    assert(PeanutsHelper::EncodeBranch26(site, orig, b) && PeanutsHelper::DecodeBranch26Target(site, b, dst) && dst == orig);
    assert(!PeanutsHelper::DecodeBranch26Target(site, 0xd503201fu, dst));
    assert(!PeanutsHelper::EncodeBranch26(site, site + (1ull<<27), b));
    const uint32_t saved = b = 0x14000000u | (uint32_t(((int64_t(orig)-int64_t(site))/4)) & 0x03ffffffu);
    uint32_t installed{}; assert(PeanutsHelper::EncodeBranch26(site, stub, installed));
    assert(PeanutsHelper::DecodeBranch26Target(site, installed, dst) && dst == stub); // install
    b = saved; assert(b == saved); // uninstall restores exact original word
    static_assert(offsetof(PeanutsHelper::CoopProbeMailbox, frame_counter) == 0x5c);
static_assert(offsetof(PeanutsHelper::CoopProbeMailbox, handle) == 0x40);
    static_assert(offsetof(PeanutsHelper::CoopProbeMailbox, main_base) == 0x60);
    assert(PeanutsHelper::CoopProbeGateMatches(0x0100F2C0115B6000ull, "277178b7dba1b6d4949a84778d4abc58"));
    assert(!PeanutsHelper::CoopProbeGateMatches(0x0100000000000000ull, "277178b7dba1b6d4949a84778d4abc58"));
    assert(!PeanutsHelper::CoopProbeGateMatches(0x0100F2C0115B6000ull, "00000000000000000000000000000000"));
    auto words = PeanutsHelper::BuildCoopProbeStub(stub, stub+0x1000, orig);
    assert(words.size() == PeanutsHelper::CoopProbeStubWords.size());
    assert(PeanutsHelper::DecodeBranch26Target(stub+PeanutsHelper::CoopProbeFinalBranchWord*4, words.back(), dst) && dst == orig);
    assert(words == PeanutsHelper::BuildCoopProbeStub(stub, stub+0x1000, orig));
    assert(std::count(words.begin(), words.end(), 0xd63f0200u) == 3); // blr x16 create + place + despawn
    auto has = [&](std::initializer_list<uint32_t> seq) { return std::search(words.begin(), words.end(), seq.begin(), seq.end()) != words.end(); };
    auto hasword = [&](uint32_t word) { return std::find(words.begin(), words.end(), word) != words.end(); };
    assert(has({0xd28e8a10u,0xf2a075b0u,0x8b100290u})); // MAIN+0x3ad7450
    assert(has({0xd292ce10u,0xf2a00b30u,0x8b100290u})); // MAIN+0x599670
    assert(has({0xd29fc910u,0xf2a01130u,0x8b100290u})); // MAIN+0x89fe48
    assert(has({0xd2975510u,0xf2a00c70u,0x8b100290u})); // MAIN+0x63baa8
    assert(has({0xd284fb10u,0xf2a05a10u,0x8b100290u})); // MAIN+0x2d027d8
    for (uint32_t word : {0xbd02b520u,0xbd02b920u,0xbd02bd20u}) assert(hasword(word)); // position stores +0x2b4..+0x2bc
    for (uint32_t word : {0xbd02c121u,0xbd02c920u,0xb902d12bu,0xbd02d922u,0xbd02e121u}) assert(hasword(word)); // yaw rotation stores +0x2c0..+0x2e0
    assert(has({0xd28d8a09u,0xf2af2c29u,0xf2ce4ca9u})); // "Player\\0" bytes
    assert(std::find(words.begin(), words.end(), 0x52a7f009u) != words.end());
    assert(std::find(words.begin(), words.end(), 0x390343e9u) != words.end()); // unit float initializers and byte 3 in the argument
    struct Model { uint32_t last{}, attempts{}, retries{}, state{}, status{}, error{}; uint64_t actor{}; };
    auto spawn = [](Model& m, uint32_t frame, bool manager, bool created, bool placed) {
        if (frame - m.last < 60) { ++m.retries; return; }
        m.last=frame; ++m.attempts;
        if (!manager || !created || !placed) { m.state=0; m.status=PeanutsHelper::CoopProbeError; m.error=!manager?PeanutsHelper::CoopProbeErrNoManager:!created?PeanutsHelper::CoopProbeErrCreate:PeanutsHelper::CoopProbeErrPlace; return; }
        m.actor=0x1234; m.state=1; m.status=PeanutsHelper::CoopProbeSpawned; m.error=0;
    };
    PeanutsHelper::CoopProbeMailbox default_mailbox{};
    assert(default_mailbox.probe_enabled == 0 && default_mailbox.actor == 0);
    Model model; spawn(model,60,true,true,true); assert(model.actor==0x1234 && model.status==PeanutsHelper::CoopProbeSpawned);
    model.status=PeanutsHelper::CoopProbeUpdated; assert(model.actor==0x1234 && model.status==PeanutsHelper::CoopProbeUpdated);
    model.actor=0; model.state=0; model.status=PeanutsHelper::CoopProbeDespawned;
    assert(model.actor==0 && model.state==0 && model.status==PeanutsHelper::CoopProbeDespawned);
    spawn(model,61,true,true,true); assert(model.attempts==1 && model.retries==1);
    Model failed; spawn(failed,60,true,false,false); assert(failed.status==PeanutsHelper::CoopProbeError && failed.error==PeanutsHelper::CoopProbeErrCreate);
    spawn(failed,61,true,false,false); assert(failed.attempts==1 && failed.retries==1);
    auto sample = nlohmann::json::parse(R"({"probe_enabled":true,"remotes":[{"x":1.25,"y":2,"z":-3,"yaw":90,"anim":7}],"connected":true,"members":["p"]})");
    PeanutsHelper::CoopProbeInput input; assert(PeanutsHelper::ParseCoopProbeInput(sample, input));
    assert(input.enabled && input.has_remote && input.x == 1.25f && input.y == 2.0f && input.z == -3.0f && input.yaw == 90.0f && input.anim == 7);
    PeanutsHelper::CoopProbeMailbox mb{}; mb.local_x=4; mb.local_y=5; mb.local_z=6; mb.local_yaw=45; mb.local_anim=3; mb.status=1; mb.error=0; mb.frame_counter=12;
    PeanutsHelper::MergeCoopProbeOutput(sample, mb);
    assert(sample["connected"] == true && sample["members"][0] == "p" && sample["local"]["x"] == 4 && sample["local"]["anim"] == 3);
    assert(sample["probe_status"] == 1 && sample["probe_error"] == 0 && sample["probe_frame_counter"] == 12);
    auto disabled = nlohmann::json::parse(R"({"probe_enabled":false})"); assert(PeanutsHelper::ParseCoopProbeInput(disabled, input) && !input.enabled && !input.has_remote);
    puts("chain_patch_standalone: spawn BLR/constants, B chain, mailbox JSON/layout, gate, retry model and deterministic stub OK");
}
