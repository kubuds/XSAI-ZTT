#!/usr/bin/env bash
set -euo pipefail

# Remote example:
#   export XSAI_ROOT=$HOME/xsai-ztt AME_SPIKE_ROOT=$HOME/ame-spike
#   export LD_LIBRARY_PATH=$HOME/tools/gcc13/lib:$HOME/.local/lib
#   export RISCV_GCC=/path/to/riscv64-unknown-linux-gnu-gcc

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
XSAI_ROOT=${XSAI_ROOT:-$(cd "$SCRIPT_DIR/../.." && pwd)}
AME_SPIKE_ROOT=${AME_SPIKE_ROOT:-$(cd "$XSAI_ROOT/../sources/AME_spike" && pwd)}
RISCV_GCC=${RISCV_GCC:-$(command -v riscv64-unknown-linux-gnu-gcc || true)}
if [[ -z "${RISCV_GCC}" ]]; then
  RISCV_GCC=/home/w/Documents/deepseek-harness/default-workspace/.local/share/ruyi/binaries/x86_64/gnu-upstream-0.20260201.0/bin/riscv64-unknown-linux-gnu-gcc
fi
MAX_CYCLES=${MAX_CYCLES:-5000}

if [[ "${1:-}" == "--build" ]]; then
  NO_XSDEV_IMAGE=1 NOOP_HOME=${NOOP_HOME:-$XSAI_ROOT} WITH_CHISELDB=0 \
    make -C "$XSAI_ROOT" emu CONFIG=ZttDifftestConfig NUM_CORES=1 -j8
fi

mkdir -p "$XSAI_ROOT/build"
"$RISCV_GCC" -nostdlib -static -no-pie -march=rv64imafdc -mabi=lp64d \
  -T "$XSAI_ROOT/docs/ztt/amespike-smoke.ld" \
  -o "$XSAI_ROOT/build/ztt-smoke.elf" \
  "$XSAI_ROOT/docs/ztt/amespike-smoke.S"

exec "$XSAI_ROOT/build/emu" \
  -b 0 -e 0 -C "$MAX_CYCLES" \
  --diff="$AME_SPIKE_ROOT/difftest/build/riscv64-spike-so" \
  -i "$XSAI_ROOT/build/ztt-smoke.elf"
