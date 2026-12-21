// AArch64 guest-thread probe entry. BuildCoopProbeStub patches the mailbox ADR and final B.
// ABI notes copied from TOTKDroid runtime/coop.c are adjacent to coop_probe_stub.h.
.text
.global coop_probe_stub_template
coop_probe_stub_template:
    stp x16, x17, [sp, #-16]!
    mrs x16, nzcv
    sub sp, sp, #16
    str x16, [sp]
    adr x16, #0                  // installer relocates to mailbox
    ldr w17, [x16, #0]
    movz w16, #0x5052
    cmp w17, w16
    b.ne .Llight_exit
    adr x16, #0                  // installer relocates to mailbox
    ldr w17, [x16, #8]
    cbnz w17, .Lenabled
    ldr x17, [x16, #0x38]       // actor
    cbnz x17, .Lfull_entry
    movz w17, #0
    str w17, [x16, #0x54]       // disabled
    ldr w17, [x16, #0x5c]
    add w17, w17, #1
    str w17, [x16, #0x5c]
    b .Llight_exit
.Lenabled:
    b .Lfull_entry
.Llight_exit:
    ldr x16, [sp]
    add sp, sp, #16
    msr nzcv, x16
    ldp x16, x17, [sp], #16
    b .Lfinal_branch
.Lfull_entry:
    ldr x16, [sp]
    add sp, sp, #16
    msr nzcv, x16
    ldp x16, x17, [sp], #16
    sub sp, sp, #400
    stp x0, x1, [sp, #0]
    stp x2, x3, [sp, #16]
    stp x4, x5, [sp, #32]
    stp x6, x7, [sp, #48]
    stp x8, x9, [sp, #64]
    stp x10, x11, [sp, #80]
    stp x12, x13, [sp, #96]
    stp x14, x15, [sp, #112]
    stp x16, x17, [sp, #128]
    stp x18, x19, [sp, #144]
    stp x20, x21, [sp, #160]
    stp x22, x23, [sp, #176]
    stp x24, x25, [sp, #192]
    stp x26, x27, [sp, #208]
    stp x28, x29, [sp, #224]
    str x30, [sp, #240]
    stp q0, q1, [sp, #256]
    stp q2, q3, [sp, #288]
    stp q4, q5, [sp, #320]
    stp q6, q7, [sp, #352]
    mrs x16, nzcv
    str x16, [sp, #384]
    adr x19, #0                  // installer relocates to mailbox
    ldr x20, [x19, #0x60]       // main_base
    ldr w9, [x19, #0x5c]
    add w9, w9, #1
    str w9, [x19, #0x5c]
    ldr w9, [x19, #0x08]
    cbnz w9, .Lenabled_dispatch
    ldr x9, [x19, #0x38]
    cbz x9, .Lfull_exit
    mov x0, x9
    movz w1, #0
    movz x16, #0xbaa8
    movk x16, #0x0063, lsl #16
    add x16, x20, x16           // main_base + 0x63baa8
    blr x16
    str xzr, [x19, #0x38]
    str xzr, [x19, #0x40]
    str xzr, [x19, #0x48]
    str wzr, [x19, #0x50]
    movz w9, #4
    str w9, [x19, #0x54]        // status=despawned
    str wzr, [x19, #0x58]
    b .Lfull_exit
.Lenabled_dispatch:
    ldr x9, [x19, #0x38]
    cbz x9, .Lspawn_dispatch
    b .Lupdate_actor
.Lspawn_dispatch:
    ldr x9, [x19, #0x40]
    cbnz x9, .Ltry_place
    ldr w9, [x19, #0x5c]
    ldr w10, [x19, #0x34]       // last_attempt_frame
    sub w9, w9, w10
    cmp w9, #60
    b.lo .Lfull_exit
    ldr w9, [x19, #0x5c]
    str w9, [x19, #0x34]
    ldr x9, [x19, #0x40]        // handle[0]
    cbnz x9, .Ltry_place
    movz x16, #0x7450
    movk x16, #0x03ad, lsl #16
    add x16, x20, x16
    ldr x0, [x16]               // actor manager
    cbz x0, .Lerr_manager
    sub sp, sp, #0x400          // coop.c stack object area, 16-byte aligned
    mov x9, sp
    mov x10, #96
.Lzero_args:
    str xzr, [x9], #8
    subs x10, x10, #1
    b.ne .Lzero_args            // clear args/descriptor/name storage through +0x2ff
    add x1, sp, #0x20
    add x9, sp, #0x200
    str x9, [x1]
    movz x9, #0x6c50
    movk x9, #0x7961, lsl #16
    movk x9, #0x7265, lsl #32
    str x9, [sp, #0x200]        // "Player\\0"
    add x2, sp, #0x40
    ldr s0, [x19, #0x0c]
    str s0, [sp, #0x40]
    ldr s0, [x19, #0x10]
    str s0, [sp, #0x44]
    ldr s0, [x19, #0x14]
    str s0, [sp, #0x48]
    ldr s0, [x19, #0x18]        // remote yaw degrees, quantized to tenths of a degree
    fmov s1, #10.0
    fmul s0, s0, s1
    fcvtzs w9, s0
    mov w10, #3600
    sdiv w11, w9, w10
    msub w9, w11, w10, w9
    cmp w9, #0
    b.ge .Lyaw_positive
    add w9, w9, #360
.Lyaw_positive:
    add x16, x19, #0x100        // installer-built sin/cos degree table
    add x9, x16, w9, uxtw #3
    ldr s0, [x9]                // sin(yaw)
    ldr s1, [x9, #4]            // cos(yaw)
    str s1, [sp, #0x4c]
    str wzr, [sp, #0x50]
    str s0, [sp, #0x54]
    str wzr, [sp, #0x58]
    movz w9, #0x3f80, lsl #16
    str w9, [sp, #0x5c]
    str wzr, [sp, #0x60]
    fneg s2, s0
    str s2, [sp, #0x64]
    str wzr, [sp, #0x68]
    str s1, [sp, #0x6c]
    str w9, [sp, #0x70]
    str w9, [sp, #0x74]
    str w9, [sp, #0x78]
    movz x16, #0x27d8
    movk x16, #0x02d0, lsl #16
    add x16, x20, x16
    str x16, [sp, #0x80]
    movz w9, #3
    strb w9, [sp, #0xd0]
    add x3, x19, #0x40          // &handle[0]
    movz w4, #1
    mov x5, xzr
    mov x6, xzr
    mov x7, xzr
    movz x16, #0x9670
    movk x16, #0x0059, lsl #16
    add x16, x20, x16           // main_base + 0x599670
    blr x16
    add sp, sp, #0x400
    and w9, w0, #0xff
    cbz w9, .Lerr_create
.Ltry_place:
    ldr w9, [x19, #0x40]
    and w9, w9, #0xffff
    cmp w9, #3
    b.ne .Lfull_exit            // creation is pending; next frame checks again
    ldr x9, [x19, #0x48]        // handle[1], the pending actor object
    cbz x9, .Lerr_place
    add x0, x19, #0x40          // &handle[0]
    movz w1, #1
    movz x16, #0xfe48
    movk x16, #0x0089, lsl #16
    add x16, x20, x16           // main_base + 0x89fe48
    blr x16
    cbz x0, .Lerr_place
    str x0, [x19, #0x38]        // actor
    str xzr, [x19, #0x40]
    str xzr, [x19, #0x48]
    movz w9, #2
    str w9, [x19, #0x50]        // state=spawned
    str w9, [x19, #0x54]        // status=spawned
    str wzr, [x19, #0x58]       // error=none
    b .Lfull_exit
.Lupdate_actor:
    str wzr, [x19, #0x58]
    ldr x9, [x19, #0x38]
    ldr s0, [x19, #0x0c]
    str s0, [x9, #0x2b4]
    ldr s0, [x19, #0x10]
    str s0, [x9, #0x2b8]
    ldr s0, [x19, #0x14]
    str s0, [x9, #0x2bc]
    ldr s0, [x19, #0x18]
    fmov s1, #10.0
    fmul s0, s0, s1
    fcvtzs w10, s0
    mov w11, #3600
    sdiv w12, w10, w11
    msub w10, w12, w11, w10
    cmp w10, #0
    b.ge .Lupdate_yaw_positive
    add w10, w10, #3600
.Lupdate_yaw_positive:
    add x16, x19, #0x100
    add x10, x16, w10, uxtw #3
    ldr s0, [x10]
    ldr s1, [x10, #4]
    str s1, [x9, #0x2c0]
    str wzr, [x9, #0x2c4]
    str s0, [x9, #0x2c8]
    str wzr, [x9, #0x2cc]
    movz w11, #0x3f80, lsl #16
    str w11, [x9, #0x2d0]
    str wzr, [x9, #0x2d4]
    fneg s2, s0
    str s2, [x9, #0x2d8]
    str wzr, [x9, #0x2dc]
    str s1, [x9, #0x2e0]
    movz w11, #0x103           // updated | remote animation unavailable
    str w11, [x19, #0x54]
    bl .Lread_local_player
    b .Lfull_exit
.Lread_local_player:
    movz x14, #0x7528
    movk x14, #0x03ad, lsl #16
    add x14, x20, x14
    ldr x14, [x14]
    cbz x14, .Llocal_chain2
    add x14, x14, #0x330
    ldr x9, [x14]
    cbz x9, .Llocal_chain2
    b .Lvalidate_local1
.Llocal_chain2:
    movz x14, #0xa570
    movk x14, #0x03ad, lsl #16
    add x14, x20, x14
    ldr x14, [x14]
    cbz x14, .Llocal_chain3
    add x14, x14, #0xa0
    ldr x9, [x14]
    cbz x9, .Llocal_chain3
    b .Lvalidate_local2
.Llocal_chain3:
    movz x14, #0xb2b0
    movk x14, #0x03ad, lsl #16
    add x14, x20, x14
    ldr x14, [x14]
    cbz x14, .Llocal_missing
    add x14, x14, #0x288
    ldr x9, [x14]
    cbz x9, .Llocal_missing
    b .Lvalidate_local3
.Lvalidate_local1:
    // coop.c can_read() also validates mapped ranges; this stub can null-check chain
    // pointers and then directly read the guest fields in the active game address space.
    ldr x11, [x9]
    movz x12, #0x3078
    movk x12, #0x0363, lsl #16
    add x12, x20, x12
    cmp x11, x12
    b.ne .Llocal_chain2
    ldr w11, [x9, #0x24]
    cmp w11, #2
    b.lo .Llocal_chain2
    cmp w11, #6
    b.hi .Llocal_chain2
    ldr x11, [x9, #0x18]
    cbz x11, .Llocal_chain2
    ldr w13, [x11]
    movz w12, #0x6c50
    movk w12, #0x7961, lsl #16
    cmp w13, w12
    b.ne .Llocal_chain2
    ldrh w13, [x11, #4]
    movz w12, #0x7265
    cmp w13, w12
    b.ne .Llocal_chain2
    ldrb w13, [x11, #6]
    cbnz w13, .Llocal_chain2
    b .Llocal_found
.Lvalidate_local2:
    ldr x11, [x9]
    movz x12, #0x3078
    movk x12, #0x0363, lsl #16
    add x12, x20, x12
    cmp x11, x12
    b.ne .Llocal_chain3
    ldr w11, [x9, #0x24]
    cmp w11, #2
    b.lo .Llocal_chain3
    cmp w11, #6
    b.hi .Llocal_chain3
    ldr x11, [x9, #0x18]
    cbz x11, .Llocal_chain3
    ldr w13, [x11]
    movz w12, #0x6c50
    movk w12, #0x7961, lsl #16
    cmp w13, w12
    b.ne .Llocal_chain3
    ldrh w13, [x11, #4]
    movz w12, #0x7265
    cmp w13, w12
    b.ne .Llocal_chain3
    ldrb w13, [x11, #6]
    cbnz w13, .Llocal_chain3
    b .Llocal_found
.Lvalidate_local3:
    ldr x11, [x9]
    movz x12, #0x3078
    movk x12, #0x0363, lsl #16
    add x12, x20, x12
    cmp x11, x12
    b.ne .Llocal_missing
    ldr w11, [x9, #0x24]
    cmp w11, #2
    b.lo .Llocal_missing
    cmp w11, #6
    b.hi .Llocal_missing
    ldr x11, [x9, #0x18]
    cbz x11, .Llocal_missing
    ldr w13, [x11]
    movz w12, #0x6c50
    movk w12, #0x7961, lsl #16
    cmp w13, w12
    b.ne .Llocal_missing
    ldrh w13, [x11, #4]
    movz w12, #0x7265
    cmp w13, w12
    b.ne .Llocal_missing
    ldrb w13, [x11, #6]
    cbnz w13, .Llocal_missing
.Llocal_found:
    ldr s0, [x9, #0x2b4]
    str s0, [x19, #0x20]
    ldr s0, [x9, #0x2b8]
    str s0, [x19, #0x24]
    ldr s0, [x9, #0x2bc]
    str s0, [x19, #0x28]
    // coop.c yaw=atan2f(r[2],r[8]); AArch64 stub has no equivalent libm call,
    // so preserve old local_yaw and set the explicit unsupported-output error bit.
    movz w11, #0x18           // yaw unavailable | local animation unavailable
    str w11, [x19, #0x58]
    ret
.Llocal_missing:
    movz w11, #0x1c           // local player, yaw and animation unavailable
    str w11, [x19, #0x58]
    ret
.Lerr_manager:
    movz w9, #1
    b .Lset_error
.Lerr_create:
    movz w9, #2
    b .Lset_error
.Lerr_place:
    movz w9, #3
.Lset_error:
    str w9, [x19, #0x58]
    movz w10, #5
    str w10, [x19, #0x54]
    str wzr, [x19, #0x40]
    str wzr, [x19, #0x48]
    str wzr, [x19, #0x50]
.Lfull_exit:
    ldr x16, [sp, #384]
    msr nzcv, x16
    ldp q0, q1, [sp, #256]
    ldp q2, q3, [sp, #288]
    ldp q4, q5, [sp, #320]
    ldp q6, q7, [sp, #352]
    ldp x0, x1, [sp, #0]
    ldp x2, x3, [sp, #16]
    ldp x4, x5, [sp, #32]
    ldp x6, x7, [sp, #48]
    ldp x8, x9, [sp, #64]
    ldp x10, x11, [sp, #80]
    ldp x12, x13, [sp, #96]
    ldp x14, x15, [sp, #112]
    ldp x16, x17, [sp, #128]
    ldp x18, x19, [sp, #144]
    ldp x20, x21, [sp, #160]
    ldp x22, x23, [sp, #176]
    ldp x24, x25, [sp, #192]
    ldp x26, x27, [sp, #208]
    ldp x28, x29, [sp, #224]
    ldr x30, [sp, #240]
    add sp, sp, #400
.Lfinal_branch:
    nop                           // installer patches this word to B original frame-step stub
