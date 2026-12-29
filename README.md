# Gemma ToolKit

Gemma ToolKit is an Android application that runs Gemma 4 tools on your phone.
All tools share one local LiteRT-LM engine.
No tool loads a second copy of the model.

## Tools

- **RedPen**: Take a photo of handwritten math. RedPen finds the first wrong line and keeps its original interface and logic. RedPen always runs on the device.
- **See**: Point the camera to hear a short description of the main object, its position, and how to use it. If you ask about a path, See gives obstacle warnings first and ends with: "I can't judge if it's safe. Check with your cane or a guide."
- **Form helper**: Scan a paper form to get plain-language field explanations and voice answers. The application encrypts saved forms on the device with Android Keystore AES-256-GCM. ID, bank, and card numbers are masked and not saved.
- **Class notes**: Record lectures in the background with a microphone foreground service. Audio stays on the device. Notes, transcript, and quiz flashcards are saved in Room.
- **Notice to calendar**: Scan or pick a notice photo. The tool extracts event, date, time, venue, fee, and deadline. Missing or unclear fields are marked. The tool never guesses a date or year. **Add to calendar** opens your calendar application with `Intent.ACTION_INSERT` and needs no calendar permission.
- **Scam check**: Paste a suspicious SMS, chat message, or link, or scan a screenshot offline. The tool runs local heuristic checks for urgent threats, OTP or PIN traps, receive-money traps, shortened links, IP links, and lookalike domains. When a local model is downloaded, Gemma 4 adds a short explanation. Nothing is sent to the cloud.

## Easy Cloud Switch

You can switch between **On-device** and **Cloud** from Home, See, or the top **AI engine** section in Settings.

1. Tap **Cloud**.
2. If no key is saved, the bottom sheet opens.
3. Read and accept the consent statement.
4. Tap **Get key** to open Google AI Studio, or paste an existing key.
5. Tap **Test and use**. The application sends a small real test request to `gemma-4-26b-a4b-it`.

Privacy rules:
- The API key is encrypted on the device with Android Keystore AES-256-GCM.
- Cloud applies to **See** and **Notice to calendar** only.
- On wrong key, no internet, or rate limit errors, the tool falls back to on-device and shows the reason.
- Every answer shows which engine produced it.
- Audio in **Class notes** always stays on the device.
- **RedPen** always stays on the device.

## Models

The application selects a local model from `ActivityManager.MemoryInfo.totalMem`:

| Device RAM | Recommended model | Size | SHA-256 |
| --- | --- | --- | --- |
| 10.5 GiB or more | Gemma 4 E4B (`gemma-4-E4B-it.litertlm`) | 3.25 GiB (`3,486,040,064` bytes) | `5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d` |
| 5.5 to 10.5 GiB | Gemma 4 E2B (`gemma-4-E2B-it.litertlm`) | 2.31 GiB (`2,481,831,936` bytes) | `3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415` |
| Below 5.5 GiB | Not supported | - | - |

WorkManager downloads the model in the background with a `dataSync` foreground service, HTTP `Range` resume, retry backoff, and SHA-256 verification.

## Build Requirements

- JDK 17
- Gradle 9.8.2 (or later compatible with AGP 9.4.1)
- Android SDK `compileSdk 37`, `targetSdk 36`, `minSdk 26`

## Build Commands

Run unit tests and build the debug APK:

```powershell
gradle :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

Build unsigned release APKs for all supported architectures:

```powershell
gradle :app:assembleRelease -PbuildAllAbis=true --no-daemon
```

## Supported Architectures

The release workflow builds unsigned APKs for `arm64-v8a`, `x86_64`, and a universal APK.
LiteRT-LM `0.21.0` supplies native libraries for `arm64-v8a` and `x86_64` only.
`armeabi-v7a` and `x86` are not included because the runtime has no native libraries for those architectures.

## CI/CD Release Workflow

The workflow file is `.github/workflows/release.yml`.
- Triggers on tags that match `v*` and on manual `workflow_dispatch`.
- Sets up JDK 17 and Gradle 9.8.2.
- Runs unit tests.
- Builds unsigned release APKs with `-PbuildAllAbis=true`.
- Uploads APKs as workflow artifacts.
- Creates a GitHub Release when a `v*` tag is pushed.

No signing secrets are required.
