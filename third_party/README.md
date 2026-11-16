# Third-party sources

- `decoder-flac/src` is the unmodified FLAC module main source from AndroidX Media3 **1.11.1**, commit `8c6678b657ede1e7883fc164ef73ed483c7796c3`. Copyright The Android Open Source Project; Apache License 2.0. See `androidx-media-LICENSE`. The Gradle build file and keep rules are K Music's integration.
- `tools/prepare_native.py` checks out Xiph **libFLAC 1.5.0**, commit `1507800de4b70e21be71f38caa0d9079d0bc6e45`. The library license is retained in `libFLAC-COPYING.Xiph` and in the fetched source. No FLAC command-line programs are shipped in the APK.
- AndroidX Media3 Maven artifacts are pinned to **1.11.1**. They and their transitive dependencies retain their own licenses.

This file documents reused source; it does not assign a new license to the original K Music application code. Before public distribution, review all bundled native and JVM dependency notices.
