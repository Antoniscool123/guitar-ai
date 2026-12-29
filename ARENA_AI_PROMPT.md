# Task for Autonomous Coding Agent

Build a complete, production-ready, **offline-first AI Guitar Coach Android app** with local on-device AI (`llama.cpp`), real-time guitar DSP, and a **polished, Gemini-inspired minimalist UI**. **The app's default UI and AI-coach language must be Danish** (with English selectable in Settings for the AI coach). Configure **GitHub Actions CI/CD** so every push to `main` and every manual `workflow_dispatch` compiles and uploads an **installable `arm64-v8a` APK artifact**.

> **LOCKED UI STARTER FILES INCLUDED IN THIS ZIP:**
> Keep the following 7 pre-built files **verbatim** — do **not** alter their color tokens, typography, shapes, spacing tokens, `AiSparkIcon`, or `FloatingNavBar` dimensions:
> - `app/src/main/java/com/aiguitarcoach/ui/theme/Color.kt`
> - `app/src/main/java/com/aiguitarcoach/ui/theme/Type.kt`
> - `app/src/main/java/com/aiguitarcoach/ui/theme/Shape.kt`
> - `app/src/main/java/com/aiguitarcoach/ui/theme/Spacing.kt`
> - `app/src/main/java/com/aiguitarcoach/ui/theme/Theme.kt`
> - `app/src/main/java/com/aiguitarcoach/ui/components/AiSparkIcon.kt`
> - `app/src/main/java/com/aiguitarcoach/ui/navigation/FloatingNavBar.kt`
>
> Build the entire rest of the app on top of `GuitarCoachTheme`, `GuitarTheme.colors`, `GuitarTheme.spacing`, `GuitarShapes`, `tabularStyle(...)`, `MonospaceTabTextStyle`, `AiSparkIcon`, `FloatingNavBar`, and `MainNavDestination`. (`AppDestination.kt` should reuse `MainNavDestination` and only add the `SETTINGS` route — do **not** duplicate the enum.)

> **Dependency requirement for the locked UI files:**
> - Kotlin **`1.9+` / `2.x`** (required for `Enum.entries`)
> - Compose BOM **`>= 2024.04.01`** (required for Material 3 `surfaceContainer*` roles)
> - `androidx.compose.material:material-icons-extended` (required for `Icons.Rounded.Insights`, `MusicNote`, `Tune`)

---

## 0. Agent Execution Rules (CRITICAL — Follow Strictly)

1. **Assume no local Android SDK, NDK, CMake, or emulator.**
   - You may use `git`, `python3`, `yamllint`, or `gh` for syntax checks/pushing if available.
   - If you cannot run Gradle locally, engineer the project to compile **cleanly on the first run in GitHub Actions (`ubuntu-latest`)** and execute the full static self-check in Section 8.
2. **Zero truncation or placeholders.**
   - **Never** write `// ...`, `/* rest unchanged */`, `TODO`, `NotImplementedError()`, or empty stub screens.
   - Every file must be **100% complete** with all imports, valid package declarations, and full implementations.
3. **No empty git submodules.**
   - Do **not** use `git submodule add` for `llama.cpp` (submodules break as empty folders under ZIP export/browser upload).
   - `.github/workflows/build-apk.yml` must clone `llama.cpp` via `git clone --depth 1 --branch <verified-tag-or-commit>` into `app/src/main/cpp/third_party/llama.cpp` and cache both source and build output via `actions/cache`. In `CMakeLists.txt`, emit a clear error message if the directory is missing locally.
4. **Optimize for reliable first-try headless CI builds.**
   - Use **manual DI (`AppContainer`)** instead of Hilt (avoids KAPT/KSP failures in headless builds).
   - Prefer a clean, type-safe repository over Android's built-in **`SQLiteOpenHelper`** (zero extra annotation processors, explicit schema migrations). Use Room **only** if you match exact compatible `kotlin` + `ksp` + `room` versions 100%.
   - Restrict `ndk.abiFilters` to **`arm64-v8a` only** to cut CI build time and memory usage.
   - Build `llama.cpp` **CPU-only** (`GGML_VULKAN=OFF`, `GGML_CUDA=OFF`, `GGML_OPENCL=OFF`, `GGML_METAL=OFF`, `LLAMA_BUILD_TESTS=OFF`, `LLAMA_BUILD_EXAMPLES=OFF`, `LLAMA_BUILD_SERVER=OFF`).
   - Include Gradle wrapper files (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.properties`) **or**, if binary `gradle-wrapper.jar` cannot be generated in your sandbox, configure `gradle/actions/setup-gradle@v4` with an explicit verified `gradle-version` in CI — **never** let a missing `gradle-wrapper.jar` break the workflow.
5. **No invented versions, APIs, or dead links.**
   - Use only stable, well-documented, mutually compatible versions of AGP, Kotlin, Compose BOM (`>= 2024.04.01`), Material 3, Android NDK, and CMake.
   - Do **not** hardcode guessed `.gguf` download URLs. Support local `.gguf` import via Android Storage Access Framework (`OpenDocument`) and user-pasted direct download URLs (e.g., from Hugging Face).
6. **Delivery protocol.**
   - Start with a **compact file plan** listing every file you will create (marking the 7 locked starter files as kept verbatim).
   - Output every new file in full in the exact directory tree.
   - If your tools let you package, save, or commit files, do so — then end with a concise, step-by-step **Danish** guide explaining how to push to GitHub and download the APK from `Actions → Artifacts`.
   - If you risk hitting output limits, follow Section 9 priority order and state **exactly** which files remain missing instead of truncating written files.

---

## 1. Technical Architecture & File Structure

- **Language & UI:** Kotlin, Jetpack Compose, Material 3, single-activity, Compose Navigation (**all default UI strings in Danish**, centralized in `res/values/strings.xml`)
- **Architecture:** MVVM + Unidirectional Data Flow (`StateFlow` / `SharedFlow`), Kotlin Coroutines, manual DI (`AppContainer`)
- **Storage:** Local SQLite DB (practice history, exercise records, chat history, weak transitions) + Preferences DataStore (theme, tuning, BPM preferences, model path, CPU threads, coach language, noise gate)
- **Audio Engine (real-time DSP):** Android `AudioRecord` (mono PCM, 44.1/48 kHz matching native device rate) + allocation-free YIN pitch detection (reused `FloatArray` buffers in Kotlin or C++) + onset/timing offset + lightweight chromagram-based power-chord/open-chord matcher
- **Local AI:** `llama.cpp` compiled via NDK + CMake into `libguitar_llm.so` (JNI), running quantized `.gguf` models (`Q4_K_M` / `Q4_0`) on CPU with `arm64-v8a` NEON/FP16
- **SDK:** `minSdk = 26`, stable `compileSdk` / `targetSdk` (e.g., `35`), `abiFilters "arm64-v8a"`
- **App name / package:** `com.aiguitarcoach` — **AI Guitar Coach**

```text
.
├── .github/workflows/build-apk.yml
├── README.md                                  # Short Danish guide: push → Actions → APK → .gguf
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro                     # Keep rules for JNI & JSON models
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/exercises/starter_pack.json
        │   ├── cpp/
        │   │   ├── CMakeLists.txt
        │   │   └── llama_bridge.cpp           # JNI: load, streamGenerate, cancel, unload, getRuntimeInfo
        │   ├── res/
        │   │   ├── drawable/                  # Vector ic_launcher_background / ic_launcher_foreground
        │   │   ├── mipmap-anydpi-v26/         # ic_launcher.xml, ic_launcher_round.xml
        │   │   └── values/
        │   │       ├── strings.xml            # Complete Danish default UI strings
        │   │       └── themes.xml             # Edge-to-edge dark splash/window theme (#131314)
        │   └── java/com/aiguitarcoach/
        │       ├── GuitarCoachApp.kt          # Application + AppContainer init
        │       ├── MainActivity.kt            # enableEdgeToEdge() + system bar contrast
        │       ├── di/AppContainer.kt
        │       ├── ui/
        │       │   ├── theme/                 # [LOCKED] Color.kt, Type.kt, Shape.kt, Spacing.kt, Theme.kt
        │       │   ├── navigation/            # [LOCKED] FloatingNavBar.kt + AppDestination.kt (SETTINGS route only, reuses MainNavDestination)
        │       │   ├── components/
        │       │   │   ├── AiSparkIcon.kt     # [LOCKED]
        │       │   │   ├── AiGlowCard.kt
        │       │   │   ├── PillControls.kt    # TonalPillButton, FilterChipPill, StatusPill
        │       │   │   ├── MarkdownText.kt
        │       │   │   ├── PermissionCard.kt  # Calm Danish microphone permission UI
        │       │   │   ├── FretboardCanvas.kt
        │       │   │   ├── TabStripCanvas.kt
        │       │   │   ├── PitchGaugeCanvas.kt
        │       │   │   └── ProgressChartCanvas.kt
        │       │   ├── coach/                 # CoachScreen.kt, CoachViewModel.kt
        │       │   ├── practice/              # PracticeScreen.kt, PracticeViewModel.kt, PracticeLibraryContent.kt
        │       │   ├── tuner/                 # TunerScreen.kt, TunerViewModel.kt, MetronomeContent.kt
        │       │   ├── progress/              # ProgressScreen.kt, ProgressViewModel.kt, ImportTabSheet.kt
        │       │   └── settings/              # SettingsScreen.kt, SettingsViewModel.kt
        │       ├── audio/                     # AudioCaptureEngine, YinPitchDetector, OnsetDetector, ChordMatcher, MetronomeEngine
        │       ├── ai/                        # NativeLlamaBridge, LocalLlmEngine, CoachFallbackEngine, PromptBuilder, ModelManager, ModelDownloadService
        │       ├── data/                      # LocalDatabase, ExerciseRepository, SettingsRepository, Models.kt
        │       └── domain/                    # PracticeSessionEngine, SpeedRampController, TabParser, PitchMath
        └── test/java/com/aiguitarcoach/
            ├── YinPitchDetectorTest.kt        # Synthetic sine waves: E2, A2, D3, G3, B3, E4
            ├── TabParserTest.kt
            ├── SpeedRampControllerTest.kt
            └── PromptBuilderTest.kt
```

---

## 2. Detailed UI Design Rules (Built on Locked Theme Files)

- Keep `dynamicColor = false` by default (`GuitarCoachTheme(themeMode = ..., dynamicColor = false)`).
- **Accent discipline (max ~10% of screen area):** Use `GuitarTheme.colors.aiGradient` (`#7CACF8 → #A8A2FF → #C58AF9`) strictly for `AiSparkIcon`, active `AiGlowCard` borders, active progress rings, tuner zero-lock halo accent, and chart stroke. Never as full-screen backgrounds or loud fills on every button.
- **Tonal elevation, not shadows:** Step between `#131314 → #1E1F20 → #282A2C` with optional `1.dp` `#333538` hairline borders (`shadowElevation = 0.dp` on cards, `6.dp` max on floating bottom bar/composer).
- **Tabular numerals everywhere:** Wrap every BPM number, Hz value, cents offset, timing offset (`-18 ms`), timer, percentage, token/sec stat, and fret number in `tabularStyle(...)`.
- **Edge-to-Edge & Insets (MANDATORY):**
  - Call `enableEdgeToEdge()` in `MainActivity.kt` with transparent status and navigation bars matching dark/light mode (`SystemBarStyle`).
  - Set `android:windowSoftInputMode="adjustResize"` in `AndroidManifest.xml`.
  - Apply `statusBarsPadding()` to top bars and `navigationBarsPadding()` to floating bottom controls.
  - Every scrollable screen (`LazyColumn`, `verticalScroll`) needs bottom `contentPadding` ≥ `GuitarTheme.spacing.listBottomClearance` (`112.dp`) — and ≥ `GuitarTheme.spacing.coachBottomClearance` (`184.dp`) on Coach.
  - Apply `imePadding()` to the Coach composer dock so it floats cleanly above the keyboard while `FloatingNavBar` automatically hides (`rememberIsKeyboardOpen()`).
- **Minimum touch target:** `48.dp × 48.dp` on every icon button, stepper, and chip.

### Custom Components to Implement (matching locked starter files)

1. **`AiGlowCard.kt`:** `GuitarShapes.HeroCard`, `#1E1F20` surface, `20.dp` inner padding. Idle: `1.dp` `outlineVariant` border. Active (`isGlowing = true`): animated rotating/breathing `Brush.sweepGradient` (`1.5.dp`, `aiGradient` + `Color.Transparent`, alpha `0.4f ↔ 0.9f`, 2400ms).
2. **`PillControls.kt`:**
   - `StatusPill`: `30.dp` height, `#282A2C` fill, `1.dp` hairline border, `8.dp` colored dot (`statusHit`, `statusWarn`, or muted `onSurfaceVariant`), single-line `Ellipsis`.
   - `TonalPillButton`: min height `48.dp`, `GuitarShapes.Pill`, horizontal padding `20.dp` (primary: `primary`/`onPrimary`, secondary: `surfaceContainerHigh`/`onSurface` + hairline border, destructive: `statusMissContainer`/`statusMiss`).
   - `FilterChipPill`: `38.dp` visual pill inside a `48.dp` touch target row, horizontal `LazyRow` with `spacedBy(8.dp)`.
3. **`MarkdownText.kt`:** Lightweight Compose parser for `**bold**`, `` `inline code` ``, bullet lists (`- ` / `* `), numbered lists (`1. ` with `tnum`), and fenced code/tab blocks inside `GuitarShapes.CodeBlock` (`#282A2C`) using `MonospaceTabTextStyle` with `horizontalScroll` (no wrapping on ASCII tabs!).
4. **`TabStripCanvas.kt`:** Rounded `#1E1F20` card (`172.dp` height, `GuitarShapes.Card`). 6 horizontal strings (`e4` thin `1.dp` to `E2` thick `2.4.dp`) in `canvasStringLine`, fixed left gutter (`28.dp`) with labels `e B G D A E` and fade mask, subtle `canvasMeasureBar` verticals, gradient vertical playhead at `x = 28%` with soft radial wash, rounded `GuitarShapes.NoteCapsule` (`28.dp × 20.dp`) notes with bold `12.sp` `tnum` fret numbers colored upcoming/active/hit/warn/miss. Smooth horizontal scroll from monotonic audio clock with zero allocations inside draw block.
5. **`FretboardCanvas.kt`:** Rounded `#1E1F20` card (`148.dp` height, `GuitarShapes.Card`). Dynamic 6-fret window centered on active phrase (fret 0 shows thick `canvasNutBar`; shifted windows show starting fret label e.g. `5. bånd` in `tnum`). Draw `canvasFretWire` (`1.5.dp`), inlay dots (`4.dp`, `canvasFretInlay`) at frets 3/5/7/9/double-12, solid `11.dp`-radius circles for active note(s) with centered finger number (`1–4`/`0`), and pulsing hollow ring (`1.5.dp`, `#A8A2FF` @ 60%) for the next note.
6. **`PitchGaugeCanvas.kt`:** `200°` arc (`startAngle = 170f`, `sweepAngle = 200f`) representing `-50` to `+50` cents, height `220.dp`, `24.dp` horizontal padding. `10.dp` rounded-cap track (`#282A2C`), ticks every 10 cents + crisp center `0` tick, active arc from center colored `statusHit` (`±5`), `statusWarn` (`±15`), or `statusMiss` (`>15`). Smooth spring-animated marker (`dampingRatio = 0.85f`, `StiffnessMediumLow`). Inside arc center: `displayLarge` (`64.sp` `tnum`) note name (`A2` / `—`) + `StatusPill` (`110.0 Hz · +2 cents`, mint glow border when locked).
7. **`ProgressChartCanvas.kt`:** Rounded `#1E1F20` card (`200.dp` height, `16.dp` padding). 3 horizontal dashed lines (`outlineVariant`) with left `tnum` BPM axis labels (`11.sp`), smooth `2.5.dp` gradient stroke connecting `maxCleanBpm` points, vertical fill gradient fading `22% → 0%`, `4.dp` data nodes with `#1E1F20` inner ring, and warm Danish empty state if `< 2` sessions exist.

### Visual Anti-Patterns (STRICTLY FORBIDDEN)
- **No** `#000000` pure black backgrounds or neon cyberpunk colors.
- **No** heavy boxed chat bubbles for AI replies — AI replies sit directly on the open `#131314` surface with left-aligned `AiSparkIcon` (only *user* messages use `#282A2C` `GuitarShapes.UserBubble` aligned right).
- **No** heavy drop shadows (`elevation > 2.dp` on cards) or thick colored borders everywhere.
- **No** wrapping chips/pills/nav labels awkwardly on `360.dp` phones (`maxLines = 1`, `Ellipsis`).
- **No** English UI copy leaked into `res/values/strings.xml` (`Settings`, `Cancel`, `Start`, `Loading...`, `Retry`, `Save`).
- **No** blank screens when history is empty, no `.gguf` model is loaded, or mic permission is denied.

### Screens (Danish Default Copy)
1. **`CoachScreen.kt` (Start Destination):**
   - Top bar (`60.dp`, `statusBarsPadding()`): `AiSparkIcon` + `"Guitar Coach"` + clickable `StatusPill` (`"Klar offline · [model]"` / `"Basis-mode"`) → Settings + circular `48.dp` gear icon.
   - Welcome state: `"Klar til dagens pas?"`, `"Din lokale coach er klar offline."`, `AiGlowCard` (**Dagens 10-min pas**) with history-driven exercise, `Mål`/`Sidst` metrics, `"Start øvelse"` pill button + `"Spørg om råd"` text action, plus privacy hint `"100% offline · Lyd forlader aldrig telefonen"`.
   - Active chat: right-aligned user bubbles (`maxWidth 82%`), open-surface AI replies with token-by-token streaming (3 calm pulsing dots before first token), optional debug line if enabled in Settings (`"14,2 tok/s · 1,1 GB RAM · 2048 ctx"`).
   - Sticky bottom dock above `FloatingNavBar` (uses `imePadding()` when keyboard open): suggestion `FilterChipPill` row (`"Byg en 10 min warm-up"`, `"Analysér min sidste session"`, `"Hvordan får jeg renere power chords?"`, `"Hvorfor buzzer min E5?"`) + floating Composer Pill (`#282A2C`, `GuitarShapes.Composer`, min height `56.dp`, attach-last-session button, placeholder `"Spørg din coach om teknik, riffs eller øvelser…"`, send/stop circular `40.dp` button).
2. **`PracticeScreen.kt` (`Øv`):**
   - Library state: top bar (`"Øvelsesstudie"` + `"Importér"` button), category filter chips (`Alle`, `Power Chords`, `Single-Note`, `Speed Drills`, `Open Chords`, `Rhythm`, `Egne`), exercise cards (`GuitarShapes.Card`) with difficulty dots, `tnum` personal best, metadata, gradient progress bar (`achievedBpm / targetBpm`).
   - Live Session state: back button (`"Afslut"`), title, tuning pill, 3-tile metric strip (`BPM` with `-`/`+`, `NØJAGTIGHED`, `TIMING` ms + `"tidlig"/"præcis"/"sen"`), `TabStripCanvas`, `FretboardCanvas`, confidence `StatusPill` (`"Hører: E5 (92% sikker)"` or `"Lavt signal — spil højere eller justér gate"`), control row (`Auto-BPM` toggle `"+5 ved 85%"`, `64.dp` Play/Pause, Loop-takt). Show `PermissionCard` if mic denied.
   - Post-session `ModalBottomSheet` (`#1E1F20`, `GuitarShapes.BottomSheet`): `"Pas fuldført"` (+ mint record pill if new `maxCleanBpm`), `2×2` stat grid, weakest transition card, primary `"Få coaching fra AI"` button (with `AiSparkIcon`, routes to Coach and auto-sends JSON summary), secondary `"Øv igen"`.
3. **`TunerScreen.kt` (`Tuner`):**
   - Segmented pill toggle (`"Tuner"` | `"Metronom"`).
   - Tuner mode: presets (`Standard`, `Drop D`, `Eb Standard`), ref pitch chip (`"440 Hz"`), `PitchGaugeCanvas`, status cue (`"Stem ned ↓"` / `"Perfekt stemt"` / `"Stem op ↑"`), 6 circular `48.dp` string chips (`E A D G B e`) with mint lock border or tap-to-lock, live input level bar with noise-gate marker.
   - Metronom mode: `68.sp` `tnum` BPM readout + tempo name, `-5 / -1 / Play(64.dp) / +1 / +5` controls, `40–240 BPM` slider + `"Tap tempo"`, beat-dot row (accented beat 1 gradient + optional haptic), `4/4` / `3/4` / `6/8`, subdivisions (`1/4`, `1/8`, `Triol`, `1/16`), `"Lyd"` / `"Haptik"` toggles, low-latency synthesized `AudioTrack` click (no `MediaPlayer`).
4. **`ProgressScreen.kt` (`Status`):**
   - Top bar (`"Status"` + gear icon), 3 KPI cards (`"Øvetid (uge)"`, `"Streak"`, `"Pas i alt"`), exercise picker + `ProgressChartCanvas`, auto-detected `"Svage punkter"` cards with `"Øv nu"`, `"Seneste sessioner"` list, bottom actions (`"Importér tab/JSON"`, `"Eksportér"`, `"Nulstil historik"` with confirmation dialog).
5. **`SettingsScreen.kt` (`Indstillinger`):**
   - Grouped `GuitarShapes.Card` sections separated by `16.dp`:
     1. **`LOKAL AI-MODEL`** (`AiGlowCard` when active/downloading): RAM & free-storage readout (`ActivityManager.MemoryInfo`), recommended tier (`Let 1B–1.5B Q4_K_M` for 4–6 GB / `Balanceret 3B Q4_K_M` for 8+ GB), current model status + load/remove, primary `"Importér .gguf-fil"` (SAF `OpenDocument`), collapsible `"Hent via direkte .gguf-URL"` with resumable download + progress bar + pause/cancel.
     2. **`COACH & SPROG`**: `Dansk` | `Engelsk`, `"Vis debug-stats i chat"` toggle.
     3. **`LYD & MIKROFON`**: noise gate slider + live dB meter, input sensitivity slider, latency calibration (`-100` to `+100 ms`).
     4. **`UDSEENDE & FEEDBACK`**: tema (`Mørk` | `Lys` | `System`), haptik toggle.
     5. **`AVANCERET (LLM)`** (collapsed by default): CPU threads (`Auto` / `1–8`), context (`1024` / `2048` / `4096`), temperature (`0.1–1.2`, default `0.6`), max tokens (`128` / `256` / `512`, default `256`), read-only system prompt preview.

---

## 3. Audio Engine (DSP) Requirements

- Dedicated high-priority thread using `AudioRecord` with reused buffers (minimal GC pressure).
- RMS/dB level + adjustable noise gate against room noise and amp hum.
- Allocation-free YIN pitch detection with parabolic interpolation and 2–3 frame smoothing, validated from **E2 (~82.4 Hz)** to **E6 (~1318.5 Hz)**.
- Lightweight chromagram/FFT power-chord & open-chord matcher with honest confidence score.
- Monotonic audio clock (`System.nanoTime()` / sample counter) for `ms early/late` timing offsets.

---

## 4. Local AI Architecture & JNI Safety

- **Never pass raw audio to the LLM.** Emit compact JSON (`exercise`, `target_bpm`, `achieved_bpm`, `accuracy_pct`, `avg_timing_ms`, `timing_bias`, `weak_transitions`, `pitch_note`) bundled by `PromptBuilder` with the latest 3–5 sessions.
- **Anti-hallucination rule:** cite **only** metrics present in the JSON payload; output max 3–4 short, actionable tips in **Danish** (or English if selected), no filler.
- **`CoachFallbackEngine`:** works immediately on first install using rule-based **Danish** feedback derived strictly from session metrics.
- **`llama_bridge.cpp` safety:** validate `.gguf` magic header (`0x46554747` / `"GGUF"`) + available RAM before `llama_load_model_from_file`; `std::atomic<bool>` cancel flag; `llama_chat_apply_template` for chat formatting; single consistent modern `llama.cpp` C-API (no deprecated `llama_eval`); complete ProGuard `-keep` rules for JNI and JSON models.

---

## 5. Bundled Offline Exercise Pack (`starter_pack.json`)

Create **8 original exercises** (zero copyrighted tabs) with Danish title, category, difficulty, tuning, start/target BPM, string/fret events, and fingerings:
1. Kromatisk Spider Warm-Up
2. E-moll Pentatonisk Løb
3. Single-Note Alternativ-Anslag Riff
4. Power Chord Fundament (`E5 – G5 – A5`)
5. Hurtige Power Chord Skift (`A5 – C5 – D5 – G5`)
6. Palm-Muting Chug & Accent
7. Åbne Akkordskift (`Em – G – C – D`)
8. Hastighedsudfordring (16.-dels bursts med hviletakter)

---

## 6. Auto-BPM Speed Trainer Logic

- Configurable start percentage of `targetBpm` (default `60%`).
- Advance BPM by `+2`, `+5`, or `+10` after X consecutive full runs `>=` accuracy threshold (default `85%`), saving new `maxCleanBpm` records to SQLite.
- Below `60%` accuracy, gently suggest slowing down or looping the 2 weakest measures (no blocking nags).

---

## 7. GitHub Actions CI/CD (`.github/workflows/build-apk.yml`)

1. Triggers: `push` to `main`, `pull_request` to `main`, `workflow_dispatch`, and `push` tags `v*`.
2. `ubuntu-latest`, JDK 17 (`actions/setup-java@v4`), `android-actions/setup-android@v3` installing `platforms;android-35`, `build-tools;35.0.0`, `ndk;<pinned-version>`, `cmake;<pinned-version>` (**matching `app/build.gradle.kts` exactly**).
3. Cache and clone `llama.cpp` via `git clone --depth 1` pinned to a concrete stable tag/commit (skip cloning on cache hit).
4. Cache Gradle (`gradle/actions/setup-gradle@v4`) — works even without `gradle-wrapper.jar` (explicit `gradle-version` parameter or `gradle` invocation).
5. Run `testDebugUnitTest`.
6. Build debug APK (`assembleDebug`) — must always succeed without secrets.
7. If signing secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) exist, build signed `assembleRelease`; otherwise skip release gracefully without failing and note it in `$GITHUB_STEP_SUMMARY`.
8. Upload APK via `actions/upload-artifact@v4` named `ai-guitar-coach-arm64-v8a-debug` (plus release artifact if built).
9. On `v*` tags, publish a GitHub Release with APK attached (`permissions: contents: write`).

---

## 8. Mandatory Static Self-Check Before Finishing

Explicitly confirm in your final message that:
- [ ] The 7 locked starter files are completely unmodified and integrated cleanly (with `AppDestination.kt` reusing `MainNavDestination`).
- [ ] Every Kotlin file has valid `package` and complete `import`s (Compose BOM `>= 2024.04.01`, `material-icons-extended`, Kotlin `1.9+`/`2.x`).
- [ ] Zero missing resources (`@drawable`, `@string`, `@font`, `@color`) and zero unbundled `.ttf` references.
- [ ] UI audit passes: `dynamicColor = false`, no `#000000`, open-surface AI replies, `tabularStyle` on all live metrics/frets, `enableEdgeToEdge()` + `imePadding()`, `FloatingNavBar` hides on keyboard, scroll bottom clearance (`112.dp` / `184.dp`), zero leaked English UI strings, touch targets ≥ `48.dp`, `Canvas` clamped to bounds with zero overlap on `360.dp`.
- [ ] `AndroidManifest.xml` declares `RECORD_AUDIO`, `INTERNET`, `POST_NOTIFICATIONS`, `android:windowSoftInputMode="adjustResize"`, and `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` (`android:foregroundServiceType="dataSync"` if foreground download service is present).
- [ ] `CMakeLists.txt` and `llama_bridge.cpp` match the pinned `llama.cpp` API with no deprecated symbols and only link `arm64-v8a` CPU libraries.
- [ ] `app/build.gradle.kts`, `libs.versions.toml`, and `.github/workflows/build-apk.yml` share **identical** `compileSdk`, `ndkVersion`, and CMake versions.
- [ ] YAML syntax and `${{ ... }}` expressions verified (`python3` + PyYAML if available).
- [ ] Mic capture stops in `ON_PAUSE`/`ON_STOP`, denied permissions render `PermissionCard`.
- [ ] Zero `// ...`, TODO stubs, or empty functions anywhere.

---

## 9. Execution Order

1. Output compact file plan.
2. **Phase 1:** Gradle files, version catalog (Compose BOM `>= 2024.04.01`, `material-icons-extended`, Kotlin `1.9+`/`2.x`), manifest, vector app icons, Danish `strings.xml`, `themes.xml`, ProGuard rules, `README.md`, and `.github/workflows/build-apk.yml`.
3. **Phase 2:** Remaining UI components (`AiGlowCard`, `PillControls`, `MarkdownText`, `PermissionCard`, `FretboardCanvas`, `TabStripCanvas`, `PitchGaugeCanvas`, `ProgressChartCanvas`), `AppDestination.kt`, and `TunerScreen` + `MetronomeContent`.
4. **Phase 3:** DSP (`AudioCaptureEngine`, `YinPitchDetector`, `OnsetDetector`, `ChordMatcher`, `MetronomeEngine`), database, `starter_pack.json`, domain logic, and `PracticeScreen`.
5. **Phase 4:** `CMakeLists.txt`, `llama_bridge.cpp`, `LocalLlmEngine`, `CoachFallbackEngine`, `PromptBuilder`, `ModelManager`, `CoachScreen`, `ProgressScreen`, and `SettingsScreen`.
6. **Phase 5:** Unit tests, full static self-check (Section 8), and concise **Danish** step-by-step guide to push to GitHub and download the APK.
