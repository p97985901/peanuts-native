// PNRT: a package's load plan (mailbox, patches of main, guest helper code) applied to the running game: peanuts_helper.cpp
#pragma once

#include <array>
#include <string>

#include "common/common_types.h"
#include "peanuts_rt.h"
#include "coop_probe_mailbox.h"
#include "coop_probe_stub.h"

namespace Core {
class System;
}

namespace PeanutsHelper {

/// Rewriter chain for the one verified TOTK 1.4.3 frame-step site. No automatic install: callers must explicitly request it.
struct TotkFrameStepChain {
    u64 site{};
    u64 original_target{};
    u64 guest_stub{};
    u32 original_branch{};
    bool installed{};
};

/// Encode/decode an AArch64 unconditional B (not BL). Returns false on an invalid/out-of-range encoding.
[[nodiscard]] bool EncodeBranch26(u64 site, u64 target, u32& word);
[[nodiscard]] bool DecodeBranch26Target(u64 site, u32 word, u64& target);

/// Explicitly chain only TOTK title 0100F2C0115B6000 / build 277178b7dba1b6d4949a84778d4abc58 at main+0x2daa54.
[[nodiscard]] bool InstallTotkFrameStepChain(const PnRtConfig& config, u64 guest_stub, TotkFrameStepChain& chain, std::string& error);
/// Restore the exact original B after verifying the site still contains this chain's branch.
[[nodiscard]] bool RemoveTotkFrameStepChain(const PnRtConfig& config, TotkFrameStepChain& chain, std::string& error);

struct TotkProbeInstallation {
    TotkFrameStepChain chain{};
    u64 block{};
    u64 mailbox{};
    bool installed{};
};
[[nodiscard]] bool InstallTotkProbe(const PnRtConfig& config, TotkProbeInstallation& installation, std::string& error);
[[nodiscard]] bool RemoveTotkProbe(const PnRtConfig& config, TotkProbeInstallation& installation, std::string& error);

struct Result {
    bool installed{};  ///< the plan is in place and the mailbox is set on the system
    std::string error; ///< why not, when the package has a plan for this title; empty when it has none
    u64 epoch_address{}; ///< the mailbox's epoch word (0: the plan has none), for the bump at pause and resume
    u32 epoch{};         ///< the value written there at install
};

/// Reads the selected package's load plan for this build of main and applies it to the running process.
[[nodiscard]] Result Install(Core::System& system, const PnRtConfig& config, const std::array<u8, 0x20>& build_id);

} // namespace PeanutsHelper
