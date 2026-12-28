#include "refproxy.h"
#include <dlfcn.h>
#include <cstdio>
#include <cstring>
#include <cstdint>
#include <vector>

int main(int argc, char **argv) {
  const char *so = argc > 1 ? argv[1] : "/home/w/Documents/deepseek-harness/default-workspace/xiangshan-ame/sources/AME_spike/difftest/build/riscv64-spike-so";
  std::printf("sizeof(ref_state_t)=%zu\n", sizeof(ref_state_t));
  std::printf("loading %s\n", so); std::fflush(stdout);
  void *h = dlopen(so, RTLD_LAZY);
  if (!h) { std::fprintf(stderr, "dlopen failed: %s\n", dlerror()); return 2; }
  auto init_v2 = (void (*)(unsigned))dlsym(h, "difftest_init_v2");
  auto regcpy = (void (*)(void *, bool, bool))dlsym(h, "difftest_regcpy");
  auto close_fn = (void (*)())dlsym(h, "difftest_close");
  auto replay_size_fn = (size_t (*)())dlsym(h, "difftest_ame_replay_state_size");
  auto replay_save_fn = (void (*)(void *))dlsym(h, "save_ame_replay_state");
  auto replay_restore_fn = (void (*)(const void *))dlsym(h, "restore_ame_replay_state");
  auto memcpy_fn = (void (*)(uint64_t, void *, size_t, bool))dlsym(h, "difftest_memcpy");
  auto exec_fn = (void (*)(uint64_t))dlsym(h, "difftest_exec");
  if (!init_v2 || !regcpy) { std::fprintf(stderr, "missing v2 symbols\n"); return 3; }
  std::printf("calling init_v2(%zu)\n", sizeof(ref_state_t)); std::fflush(stdout);
  init_v2(sizeof(ref_state_t));
  std::printf("init_v2 returned\n"); std::fflush(stdout);

  ref_state_t in{};
  for (int i = 0; i < 32; i++) {
    in.xrf.value[i] = i == 0 ? 0 : 0x1000 + i;
    in.frf.value[i] = 0x2000 + i;
  }
  for (int i = 0; i < 64; i++) {
    in.vrf.value[i] = 0x3000 + i;
  }
  in.pc = 0x80000000;
  in.csr.privilegeMode = 3;
  in.csr.mstatus = 0x6600;
  in.csr.sstatus = 0x6600;
  in.csr.mepc = 0x80000120;
  in.csr.mcause = 0x5;
  in.fcsr.fcsr = 0x7;
  in.vcsr.vstart = 0;
  in.vcsr.vxsat = 1;
  in.vcsr.vxrm = 2;
  in.vcsr.vl = 4;
  in.triggercsr.tselect = 2;
  in.triggercsr.tdata1 = 0x1234;
  in.triggercsr.tinfo = 0x5678;
  std::printf("calling regcpy to ref\n"); std::fflush(stdout);
  regcpy(&in, DUT_TO_REF, false);
  std::printf("regcpy to ref returned\n"); std::fflush(stdout);

  ref_state_t out{};
  regcpy(&out, REF_TO_DUT, false);
  int errors = 0;
  auto check = [&](const char *name, uint64_t got, uint64_t exp) {
    if (got != exp) { std::fprintf(stderr, "%s mismatch: got=%#lx exp=%#lx\n", name, got, exp); errors++; }
  };
  for (int i = 0; i < 32; i++) {
    check("xrf", out.xrf.value[i], in.xrf.value[i]);
    check("frf", out.frf.value[i], in.frf.value[i]);
  }
  for (int i = 0; i < 64; i++) check("vrf", out.vrf.value[i], in.vrf.value[i]);
  check("pc", out.pc, in.pc);
  check("priv", out.csr.privilegeMode, in.csr.privilegeMode);
  check("mstatus.FS/VS", out.csr.mstatus & 0x6600, in.csr.mstatus & 0x6600);
  check("sstatus.FS/VS", out.csr.sstatus & 0x6600, in.csr.sstatus & 0x6600);
  check("mepc", out.csr.mepc, in.csr.mepc);
  check("mcause", out.csr.mcause, in.csr.mcause);
  check("fcsr", out.fcsr.fcsr, in.fcsr.fcsr);
  check("vxsat", out.vcsr.vxsat, in.vcsr.vxsat);
  check("vxrm", out.vcsr.vxrm, in.vcsr.vxrm);
  check("vl", out.vcsr.vl, in.vcsr.vl);
  check("tselect", out.triggercsr.tselect, in.triggercsr.tselect);
  check("tdata1", out.triggercsr.tdata1, in.triggercsr.tdata1);
  check("tinfo", out.triggercsr.tinfo, in.triggercsr.tinfo);
  if (replay_size_fn && replay_save_fn && replay_restore_fn) {
    const size_t replay_size = replay_size_fn();
    std::printf("ame_replay_state_size=%zu\n", replay_size);
    std::vector<uint8_t> replay_a(replay_size), replay_b(replay_size);
    replay_save_fn(replay_a.data());
    replay_restore_fn(replay_a.data());
    replay_save_fn(replay_b.data());
    if (replay_a != replay_b) {
      std::fprintf(stderr, "AME replay state round-trip mismatch\n");
      errors++;
    }

    if (memcpy_fn && exec_fn) {
      const uint64_t code_addr = 0x80000000ULL;
      uint32_t code[] = {
        0xa49000abU, // ame.acquire rd=x1
        0xcc3021f3U, // csrr x3, ameown
      };
      memcpy_fn(code_addr, code, sizeof(code), true);
      ref_state_t run{};
      run.pc = code_addr;
      run.csr.privilegeMode = 3;
      // Leave FS/VS disabled: set_regs_v2 must temporarily enable them while
      // loading FP/vector state, then restore the DUT's actual status bits.
      run.csr.mstatus = 1ULL << 25; // mstatus.MS = Initial, FS/VS = Off
      run.csr.sstatus = 0;
      regcpy(&run, true, false);
      std::vector<uint8_t> before(replay_size);
      replay_save_fn(before.data());
      exec_fn(2);
      ref_state_t after{};
      regcpy(&after, false, false);
      if (after.pc != code_addr + 8) {
        std::fprintf(stderr, "Ztt exec PC mismatch: got=%#lx exp=%#lx\n", after.pc, code_addr + 8);
        errors++;
      }
      if (after.xrf.value[3] != 1) {
        std::fprintf(stderr, "Ztt ameown CSR read mismatch: got=%#lx exp=1\n", after.xrf.value[3]);
        errors++;
      }
      check("MS after ame.acquire", (after.csr.mstatus >> 25) & 3, 1);
      check("mstatus FS/VS restored", after.csr.mstatus & 0x6600, 0);
      check("sstatus FS/VS restored", after.csr.sstatus & 0x6600, 0);
      std::vector<uint8_t> after_replay(replay_size);
      replay_save_fn(after_replay.data());
      if (before == after_replay) {
        std::fprintf(stderr, "Ztt state did not change after ame.acquire\n");
        errors++;
      }

      // Release ownership, then restore the saved ZTU state and check that the
      // restored AME state again reports ownership.
      uint32_t release_code[] = {
        0xa4a0002bU, // ame.release
        0xcc302273U, // csrr x4, ameown
      };
      memcpy_fn(code_addr + 8, release_code, sizeof(release_code), true);
      exec_fn(2);
      ref_state_t released{};
      regcpy(&released, false, false);
      if (released.xrf.value[4] != 0) {
        std::fprintf(stderr, "Ztt ame.release ameown mismatch: got=%#lx exp=0\n", released.xrf.value[4]);
        errors++;
      }

      replay_restore_fn(after_replay.data());
      ref_state_t rewind = released;
      rewind.pc = code_addr + 12; // re-run csrr x4, ameown
      regcpy(&rewind, true, false);
      exec_fn(1);
      ref_state_t restored{};
      regcpy(&restored, false, false);
      if (restored.xrf.value[4] != 1) {
        std::fprintf(stderr, "Ztt replay restore ameown mismatch: got=%#lx exp=1\n", restored.xrf.value[4]);
        errors++;
      }
      std::printf("Ztt exec: replay restore recovered ameown\n");
    }
  }
  if (close_fn) close_fn();
  dlclose(h);
  std::printf("v2 ABI round-trip errors=%d\n", errors);
  return errors ? 4 : 0;
}
