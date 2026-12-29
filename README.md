# AI Guitar Coach

**Offline-first AI Guitar Coach** til Android — lokal on-device AI (`llama.cpp`),
real-time guitar-DSP (YIN pitch detection, metronom, akkord-genkendelse) og et
rent, Gemini-inspireret minimalistisk UI. Alt kører **100% offline** på din telefon.

- Sprog: Dansk (standard). Engelsk vælges i Indstillinger for AI-coachen.
- Arkitektur: Kotlin + Jetpack Compose (Material 3), MVVM med `StateFlow`,
  manuel DI (`AppContainer`), lokal SQLite + Preferences DataStore.
- Platform: `minSdk 26`, `compileSdk/targetSdk 35`, kun `arm64-v8a`, CPU-only.

## Hurtig guide (Dansk)

### 1. Push til GitHub
Fra mappen `guitar-ai`:

```bash
git add -A
git commit -m "Byg: AI Guitar Coach første version"
git push origin main
```

Eller kør et manuelt build: åbn **Actions → Build APK → Run workflow**.

### 2. Hent APK'en
1. Åbn fanen **Actions** i dit repo.
2. Klik på det seneste kørselsjob (`Build arm64-v8a APK`).
3. Rul ned til **Artifacts** og download
   `ai-guitar-coach-arm64-v8a-debug`.
4. Installér `.apk`'en på en arm64 Android-telefon (tillad "Ukendte kilder").

### 3. Tilføj en .gguf-model (valgfrit)
App'en virker med det samme i **Basis-mode** (regel-baseret dansk feedback).
For lokal LLM-coaching:

- **Indstillinger → Importér .gguf-fil** (brug filvælgeren), eller
- **Indstillinger → Hent via direkte .gguf-URL** (indsæt et Hugging Face-link).

Anbefalede størrelser: **1B–1.5B Q4_K_M** (4–6 GB RAM) eller
**3B Q4_K_M** (8+ GB RAM). Ingen .gguf hentes automatisk.

### Signeret release (valgfrit)
Tilføj repo-secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD` for at bygge en signeret release-APK. Uden dem bygges kun debug.

## Udvikling
- Bygget til at kompilere rent på første kørsel i GitHub Actions (`ubuntu-latest`).
- Kør enhedstests lokalt med `./gradlew testDebugUnitTest`.

## Mappestruktur (uddrag)
```
app/src/main/cpp/         # llama_bridge.cpp + CMakeLists.txt (llama.cpp via git clone)
app/src/main/java/.../ui  # Compose-skærme bygget på de låste tema-filer
app/src/main/java/.../ai  # NativeLlamaBridge, LocalLlmEngine, CoachFallbackEngine
app/src/main/java/.../audio # AudioCaptureEngine, YinPitchDetector, MetronomeEngine
app/src/main/assets/exercises/starter_pack.json  # 8 offline øvelser
```
