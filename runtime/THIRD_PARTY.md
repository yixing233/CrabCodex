# Bundled components

codex-android is an independently developed client. Third-party names identify the components it uses.

| Component | Version/source | License information |
| --- | --- | --- |
| OpenAI Codex CLI | [rust-v0.173.0](https://github.com/openai/codex/releases/tag/rust-v0.173.0) | Apache-2.0; `licenses/codex-Apache-2.0.txt`; preserve additional notices in the official package |
| Node.js | [v24.23.0](https://github.com/nodejs/node/tree/v24.23.0) | MIT and third-party terms; `licenses/node-license.txt` |
| Alpine Linux packages | 3.24.4, aarch64 | Per-package licenses and origins in rootfs `/lib/apk/db/installed`; sources: [Alpine aports](https://gitlab.alpinelinux.org/alpine/aports) and [Alpine source archives](https://distfiles.alpinelinux.org/distfiles/) |
| PRoot | [Termux v5.1.107.104](https://github.com/termux/proot/tree/v5.1.107.104) | Termux package declares GPL-2.0; `licenses/proot-GPL-2.0.txt` |
| libtalloc | [2.5.0 source](https://www.samba.org/ftp/talloc/talloc-2.5.0.tar.gz) | Termux package declares GPL-3.0; `licenses/libtalloc-GPL-3.0.txt` |
| libandroid-shmem | [Termux libandroid-shmem](https://github.com/termux/libandroid-shmem) 0.7 | `licenses/libandroid-shmem-aarch64.txt` (Apache-2.0 notice) |
| Lucide icons | [lucide-static 1.88.0](https://www.npmjs.com/package/lucide-static/v/1.88.0) | ISC / applicable MIT notices; `licenses/lucide-LICENSE.txt` |
| Compose Markdown renderer | [v0.41.0](https://github.com/mikepenz/multiplatform-markdown-renderer/tree/v0.41.0) | Apache-2.0; `licenses/markdown-renderer-Apache-2.0.txt` |
| Highlights | [1.1.0](https://github.com/SnipMeDev/Highlights/tree/1.1.0) | Apache-2.0; `licenses/highlights-Apache-2.0.txt` |
| Termux terminal emulator/view | [v0.118.3 / 5b657c6](https://github.com/termux/termux-app/tree/5b657c6adf4304e5198951ce815fe0205dcac29c) | Upstream Apache-2.0 exception; `licenses/termux-terminal-Apache-2.0.txt` and `licenses/termux-terminal-NOTICE.txt`; provenance and local changes in `third_party/termux/` |

Download URLs and archive SHA-256 values are in `versions.lock.json`. The Node OCI image is pinned by digest. Generated native/payload SHA-256 values are in `app/src/main/assets/embedded/manifest.json`.

## Native packaging changes

`scripts/prepare-runtime.py` extracts the PRoot executable and loader as `libproot.so` and `libproot-loader.so` so Android packages them into nativeLibraryDir. It replaces the NUL-terminated ELF string `libtalloc.so.2` with `libtalloc.so` plus NUL padding in libtalloc and PRoot, preserving offsets. No other native binary patch is applied. PRoot loads the packaged loader using `PROOT_LOADER`; the shared library path is set to nativeLibraryDir.

The Termux build recipes are [proot/build.sh](https://github.com/termux/termux-packages/blob/master/packages/proot/build.sh), [libtalloc/build.sh](https://github.com/termux/termux-packages/blob/master/packages/libtalloc/build.sh), and [libandroid-shmem/build.sh](https://github.com/termux/termux-packages/blob/master/packages/libandroid-shmem/build.sh). PRoot source archive SHA-256 reported by the recipe is `7d4886c519b743afcdb30a0b796038c7bf58ecd3447e9edb517062ba3ca15de8`; libtalloc source archive SHA-256 is `912afa237510ae542a7733998eb18a12bcda35ab6729c8e2ddb43e8d0ebab007`.

The assembled rootfs retains upstream files and npm dependency licenses. The Android frontend additionally uses AndroidX/Compose, Kotlin/coroutines, OkHttp and Commons Compress as declared in `app/build.gradle.kts`.

Selected Lucide SVGs are converted to Android vector drawables with `scripts/import-lucide.py`, keeping the original geometry, 24-unit viewport and round 2-unit strokes. Source archive SHA-512 (base64): `/E43zb8yw9O9PKXZQjH9lxf/5Bqq5FhRgVx23y+b+WlHhLsMxjUMo6N59L6A18DVjBx31GRGek303JI4Ia+/2A==`.
