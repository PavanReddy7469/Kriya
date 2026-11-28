# Kriya — Offline Personal Phone Agent (Phase 1)

Kriya is a free, 100% offline personal phone agent built with **Kotlin** and **Jetpack Compose** for Android (tested for Moto G45 5G, Android 14/15, 8 GB RAM).

No paid APIs, no cloud backend, and no internet permission required.

## Phase 1 Features
- **Setup Screen (`MainActivity`)**: Grant and monitor status of Contacts, Phone/SMS, Notifications, Display Over Other Apps, and Accessibility Service, plus start/stop the floating bubble and test commands.
- **Floating Bubble (`BubbleService`)**: Foreground service (`foregroundServiceType="specialUse"`) displaying a draggable overlay bubble. Tapping opens a text command panel.
- **Offline Command Parser (`CommandParser`)**: Parses natural commands such as:
  - `set alarm 6am` / `wake me at 6:30 pm`
  - `call amma`
  - `open YouTube`
  - `sms Ravi on my way`
  - `WhatsApp Ravi hi`
- **Resolvers (`ContactResolver`, `AppResolver`)**:
  - `ContactResolver`: Resolves contacts locally with a nickname alias map (e.g., `amma -> Mom`, `nanna -> Dad`, `appa -> Dad`).
  - `AppResolver`: Resolves app names and common shortcuts (`yt -> YouTube`, `wa -> WhatsApp`) to installed packages via `<queries>`.
- **Actions & Confirmation (`IntentActions`, `ActionExecutor`)**:
  - Sets alarms with `EXTRA_SKIP_UI = true`.
  - Places calls (`ACTION_CALL`), sends SMS (`SmsManager`), launches apps, and opens WhatsApp chats with prefilled text.
  - Always prompts for confirmation before placing calls or sending SMS/WhatsApp messages.
- **Accessibility Agent (`KriyaAccessibilityService`)**: Reads the active UI tree and performs tap, type, scroll, and back actions; automatically taps WhatsApp's Send button after prefill.
- **Phase 2 Placeholder (`com.pavan.kriya.agent`)**: Reserved interface for a future on-device LLM.

## Phase 3: On-Device AI Brain (LiteRT-LM)
Kriya supports fully offline on-device screen control using **LiteRT-LM** and **Gemma-4-E2B-it** (`.litertlm`, ~2.6 GB) with zero `INTERNET` permission.

### Phase 3 Setup Steps
1. Download a compatible `Gemma-4-E2B-it` `.litertlm` model file onto your Moto G45 5G (e.g. into `Downloads`).
2. Open **Kriya** and tap **Load model** in the **On-Device AI Model** section.
3. Select the `.litertlm` file; Kriya copies it to `getExternalFilesDir("models")` with a progress bar and initializes it on **GPU** (falling back to **CPU** automatically if GPU init fails).
4. Start the floating bubble and tap it to open the command box (opening the box also pre-warms the model; it auto-releases after 5 minutes idle).
5. Command routing:
   - Phase 1 commands (`set alarm 6am`, `call amma`, `sms ...`, `WhatsApp ...`, `open ...`) run immediately offline.
   - Multi-step scripts containing `;` (e.g. `open YouTube; tap Search; type lo-fi; enter; tap first result`) run via `ScriptedBrain`.
   - Any other natural-language task runs via `LlmBrain`.

### Phase 3 Test Tasks
- `"search Telugu songs on YouTube"`
- `"open settings and turn on dark mode"`
- `"open WhatsApp and open chat with Ravi"`

## Project Structure
```text
app/src/main/java/com/pavan/kriya/
├── MainActivity.kt
├── actions/
│   ├── ActionExecutor.kt
│   └── IntentActions.kt
├── agent/
│   └── OnDeviceAgentPlaceholder.kt
├── data/
│   ├── AppResolver.kt
│   ├── ContactResolver.kt
│   └── PermissionHelper.kt
├── parser/
│   ├── CommandParser.kt
│   └── ParsedCommand.kt
├── service/
│   ├── BubbleService.kt
│   └── KriyaAccessibilityService.kt
└── ui/theme/
    └── Theme.kt
```

## Build & Run Steps

### Option 1: Android Studio
1. Open `c:\Project Kriya\Kriya` in **Android Studio** (Ladybug or newer recommended).
2. Let Gradle sync using the included Gradle Wrapper (`8.11.1`).
3. Connect your Moto G45 5G with USB Debugging enabled and click **Run**.

### Option 2: Command Line (Gradle Wrapper)
Ensure `ANDROID_HOME` is set (or `local.properties` points `sdk.dir` to your Android SDK), then run:

```powershell
# Run unit tests
.\gradlew.bat testDebugUnitTest

# Build debug APK
.\gradlew.bat assembleDebug

# Install on connected Moto G45 5G
.\gradlew.bat installDebug
```

The debug APK will be generated at `app\build\outputs\apk\debug\app-debug.apk`.
