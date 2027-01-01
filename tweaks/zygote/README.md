# Shared zygote part

Not a tweak. Code that `gecko-webview`, `tlsfix` and `touchwiz` use to run a class in the zygote, before any app is forked.
Android 4.1 to 4.4, root.

| Part | What it does |
|---|---|
| `native/hook.c` | `/system/lib/libP.so`, loaded by `app_process`. Starts `net.ple.zygote.Start` ahead of Android. |
| `jar/` | Goes into each tweak's jar. `Start` runs every installed part, `Replace` swaps a method of Android for ours. |
| `tweak/` | `SystemPart` installs and removes the files, `ElfPatch` changes `app_process`. |

`app_process` names `libm.so` without needing it. `ElfPatch` changes that name to `libP.so`, so the file keeps its size
and no boot jar is touched.

## Add a part

1. Put the jar in `/system/framework/ple-NAME.jar` with `SystemPart.install("NAME", ...)`.
2. Give it a class `net.ple.hook.NAME.Install` with a static method `install()`.
3. Link the files of `tweak/` into the tweak's sources, as the other tweaks do.

The tweaks share `libP.so`, and `Start` comes from whichever jar is first. When either changes, raise
`ple-zygote-version` in `hook.c` and keep old parts working.

## Safety

- The changed `app_process` has to run `am` on that phone before it takes the place of the original.
- A part that fails is logged and left out. Android starts without it.
- Android starts without any part when `/system/etc/ple-zygote.off` exists, or after more than four zygote starts
  since the phone was turned on.
- The last tweak to be turned off puts the original `app_process` back.
