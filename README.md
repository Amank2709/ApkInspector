# APK Inspector

An on-device APK explorer and decompiler. Open an APK, walk its package tree, pick a class,
and read it as **Java** or as **smali** — plus the file tree, the decoded manifest,
signatures and DEX statistics. Everything runs on the phone; the app declares no network
permission at all.

## The flow

```
APK  →  packages  →  classes  →  fields & methods  →  Java | smali
```

1. **Open an APK** — from storage, from an app installed on the device, or by sharing an
   `.apk` into the app. Every ZIP entry is unpacked into the app cache.
2. **Code tab** — the package tree. Packages with class counts, single-child chains
   collapsed into one hop (`com.example.app` is one tap), breadcrumbs, and a search box
   that matches across all 12 000+ classes of a big app. Synthetic lambdas and compiler
   helpers are hidden by default, one tap to show them.
3. **Class screen** — three tabs:
   - **Members**: the class header (kind, modifiers, superclass, interfaces, source file,
     which DEX it came from) then its fields and methods with Java-style signatures and
     per-method bytecode instruction counts.
     *Tap* a member to jump to it in Java, *long-press* to jump to it in smali.
   - **Java**: readable source rebuilt from the bytecode.
   - **Smali**: the exact bytecode, disassembled.
4. **Both code panes** share one viewer: syntax highlighting, JetBrains Mono, line numbers,
   word-wrap toggle with real horizontal scrolling, find-in-file with a match counter and
   next/previous jumping, copy, share and save to `Downloads/ApkInspector/`.

## Everything else

- **Installed apps picker** — three tabs (**User / System / All**) with live counts, each
  row marked `system app` or `updated system app`, icons loaded lazily per visible row.
- **Files** — the unpacked tree with breadcrumbs, per-entry size and compression ratio.
  Search within the current folder by name, or include a slash to match an archive path.
  Results are limited to the first 500 matches.
  Text and compiled-XML files are decoded and highlighted, images previewed with their
  pixel size, anything else shown as a hex dump. Tapping a `.dex` opens its class list.
- **Info** — label, icon, package, version, min/target/compile SDK, debuggable flag,
  `extractNativeLibs`, entry and size totals, native ABIs, component counts, MD5/SHA-1/
  SHA-256 of the file (tap to copy) and the full signing certificate chain.
- **Manifest** — binary `AndroidManifest.xml` decoded by a chunk parser written from
  scratch inside this project.
- **Permissions** — searchable list of everything the APK requests.
- **DEX** — every `classes*.dex` with its real header: version, class count, method
  references charted against the 65 536 limit, string/type/proto/field counts. Tapping one
  opens a flat per-DEX class list that can sort by method count and export all smali as a zip.
- **Settings** — theme (system/light/dark), Material You colours, code font size, wrap,
  line numbers, hide-synthetic, and a switch to turn the Java decompiler off entirely on
  very large APKs.
- Material 3 throughout, light and dark, edge-to-edge on Android 15, adaptive + themed
  launcher icon, splash screen.

## How it is built

| Piece | Implementation |
| --- | --- |
| Unpacking | `java.util.zip.ZipFile`, with a zip-slip guard on every entry name |
| Binary XML | `core/AxmlDecoder.kt` — string pool, resource map, namespace/tag/attribute chunks, typed values. Written here, no external tool |
| Class index | `core/CodeIndex.kt` — reads only the class_def tables of every DEX, then builds the package tree; members are read per class on demand |
| Smali | `core/SmaliEngine.kt` |
| Java | `core/JavaDecompiler.kt` |
| DEX header | Parsed straight from the 112-byte header, so it is instant for every DEX |
| Package facts | `PackageManager.getPackageArchiveInfo` on the cached file, falling back to our own decoded manifest |
| Code viewer | One RecyclerView row per source line, so 200 000-line dumps still scroll |
| Error text | `util/Errors.kt` rewrites raw exception text into something a person can read |

The class tree, the member lists and the smali do not depend on the Java decompiler. If it
fails or runs out of memory on a huge APK, that one tab says so and the rest keeps working.

Kotlin + XML views, `minSdk 26`, `compileSdk 35`, AGP 8.9.1, Gradle 8.13.

## Layout

```
app/src/main/java/ai/protectt/apkinspector/
  core/    ApkOpener, ApkSession, ApkInfoReader, AxmlDecoder, AndroidAttrNames,
           CodeIndex, IndexLoader, SmaliEngine, JavaDecompiler
  model/   ApkNode, ApkInfo, CertInfo, DexEntry, SmaliClass
  ui/      MainActivity, ApkOverviewActivity (6 tabs), CodeFragment,
           ClassActivity + ClassViewModel + MembersFragment + SourceFragment,
           DexClassesActivity, FileViewerActivity, SettingsActivity, AboutActivity,
           CodeAdapter, CodeViewController, Rows, Adapters
  util/    Formatters, Highlighters (Java + smali + XML), Prefs, Errors, Insets, Views
app/src/test/java/.../CoreSmokeTest.kt, CodeEngineTest.kt, DecompilerSecurityTest.kt
```

## Build and test

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

The unit tests run every Android-free engine against a real APK: they decode a binary
manifest, decode up to 400 compiled `res/*.xml` files, parse DEX headers, build the whole
package index, read one class's members, disassemble it, decompile it, check that every
member-jump target resolves in both panes, and reproduce the Android XML-parser condition
that used to break decompilation. By default they use
`app/build/outputs/apk/debug/app-debug.apk` (so build first); point them elsewhere with
`-Dsample.apk=/path/to/other.apk`.

## Notes and limits

- `QUERY_ALL_PACKAGES` is declared so the installed-apps picker can list every app's
  `base.apk`. Remove it from the manifest if you only ever open files from storage.
- A handful of protected `/system/priv-app` packages cannot be read by a normal app; the
  picker explains that instead of failing silently.
- Unpacking writes the expanded APK into the app cache, so a 200 MB APK needs roughly that
  much free cache space. Opening another APK clears the previous one.
- Decompiling a very large APK costs memory. `largeHeap` is on, failures are caught
  (including `OutOfMemoryError`), and the Java decompiler can be switched off in Settings.
- Release builds keep `minifyEnabled false`: the analysis engines resolve parts of
  themselves through `ServiceLoader` and reflection, so shrinking needs a large keep list.
- Resource references in the decoded manifest print as `@0x7f10002a` — `resources.arsc` is
  not parsed, so ids are not resolved back to names.
- The release APK is **unsigned**. Add a signing config before uploading to Play.

## Licences

This app links against open source components (BSD-3-Clause, Apache-2.0 and SIL OFL 1.1).
The required notices ship inside the app: **About → Open source licences**.
