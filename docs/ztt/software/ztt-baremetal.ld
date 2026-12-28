OUTPUT_ARCH(riscv)
ENTRY(_start)
SECTIONS {
  . = 0x80000000;
  .text : { *(.text*) }
  .rodata : { *(.rodata*) *(.srodata*) }
  .data : { *(.data*) *(.sdata*) }
  .tohost : ALIGN(0x1000) { *(.tohost) }
  .bss (NOLOAD) : ALIGN(16) {
    __bss_start = .;
    *(.bss*) *(.sbss*) *(COMMON)
    __bss_end = .;
  }
  . = ALIGN(0x1000);
  __stack_bottom = .;
  . += 0x4000;
  __stack_top = .;
}
