# AtciBridge 通过 root app_process 以全类名加载（io.bandpilot.app.core.AtciBridge），
# R8 无法感知这种调用，必须保留类名与入口方法，否则 release 包无法经 rild-atci 桥接。
-keep class io.bandpilot.app.core.AtciBridge { *; }
