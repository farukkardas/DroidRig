![DroidRig — AI Agent Harness for Android](assets/droidrig.png)

**DroidRig runs an AI agent on your Android device.** Ask it to inspect an APK, turn a spreadsheet into a report, or build a small Java app. Choose the model and review tool requests before they run.

**Android 10+ · ARM64 · Root optional** &nbsp; · &nbsp; [Build from source](#build-from-source) · [Providers](#providers) · [Apache 2.0](LICENSE)

[![App Studio creates a counter app and builds a signed APK on an Android tablet.](assets/showcase/app-studio.gif)](assets/showcase/app-studio.mp4)

[Watch the 11-second demo](assets/showcase/app-studio.mp4) · Built on the tablet with App Studio.

## Try it on your device

1. [Build and install DroidRig](#build-from-source). The project is currently distributed as source code.
2. Choose **Default** for standard Android permissions or **Rooted** for superuser tools and the terminal.
3. Connect a [provider](#providers) or tap **Skip for now** to explore App Studio.

To recreate the demo without an account, tap **+ → App Studio → Create project → Save & build APK**.

<p>
  <img src="assets/showcase/access.png" width="49%" alt="Choose Default or Rooted access during setup">
  <img src="assets/showcase/picker.png" width="49%" alt="Search cloud providers, local models and custom endpoints">
</p>

| Try | What you can do |
| --- | --- |
| Check APK | Compare permissions, versions and signing certificates before installing. |
| Spreadsheets | Ask about cells, compare rows and export a new workbook. Look for **Partial** when only part of a file was read. |
| Documents | Save a PDF, Word document, Excel workbook or PowerPoint presentation. |
| Dictation | Use Android speech recognition, download Whisper Small for offline use, or connect paid OpenAI transcription. |

## Providers

Sign in with **ChatGPT**, **Claude** or **Google Antigravity** in **Settings → Providers**. Choose a model in chat. Available models and tools depend on the provider and account.

<details>
<summary><strong>API keys, local models and custom endpoints</strong></summary>

Presets include OpenAI, Claude, Gemini, DeepSeek, Grok, OpenRouter, OpenCode Zen, Groq, Mistral, Qwen, Kimi, Z.AI, MiniMax and Ollama. You can also use OpenAI-compatible or Anthropic-compatible endpoints.

Use HTTPS for remote servers. `localhost` points to the Android device. API usage and transcription may incur separate charges.

</details>

<details>
<summary><strong>Google Antigravity on Android (experimental)</strong></summary>

Complete Google sign-in in your browser, then return to DroidRig. If Antigravity asks for verification, choose **Verify**, complete the Google check, then return and choose **Sign in again**.

The model picker reads models and reasoning options from the [Antigravity session](https://antigravity.google/docs/cli/acp/). The list can differ from Gemini on the web. This integration supports chat and text or image attachments. Shell, device and file tools are disabled for this provider.

</details>

## Privacy and permissions

Chat history stays on the device. The selected provider can receive messages, attachment contents, device details and tool output. DroidRig uses Android Keystore to protect stored credentials.

Android speech services may process audio remotely. OpenAI transcription uploads the recording. Optional dictation correction sends text to a model.

**Rooted mode** adds shell, file, system and screen tools. Review commands and generated code before approving them. Stopping a run cannot undo changes.

## Build from source

Use a full JDK 17 or 21, Android SDK Platform 35, Build Tools 35.0.0, NDK 27.2.12479018 and CMake 3.22.1. Set `ANDROID_HOME` or define `sdk.dir` in `local.properties`.

From the project root, with an ARM64 device connected via ADB, run

```sh
./gradlew :app:installDebug
```

On Windows, use `.\gradlew.bat :app:installDebug`. To build without installing, run `./gradlew :app:assembleDebug`. The APK appears in `app/build/outputs/apk/debug/`.

<details>
<summary><strong>Build dependencies and licensing</strong></summary>

The first build downloads whisper.cpp, App Studio’s Android API library, Google Antigravity for Linux ARM64 musl and the compatibility components [PRoot](https://github.com/termux/proot), libtalloc and libandroid-shmem. The build checks the runtime archives against pinned hashes. Whisper Small is a separate in-app download.

The locally built APK includes Google’s unmodified Antigravity executable. It is governed by the [Antigravity terms](https://antigravity.google/terms/) and [Google Terms of Service](https://policies.google.com/terms). The Apache license covers DroidRig’s own code. See [third-party notices](app/src/main/assets/licenses/) for other components.

</details>

## Contribute

Include reproduction steps or a regression test. Run `./gradlew build test`. Keep translations in Android resources and check right-to-left layouts. Remove credentials and private data from bug reports.

[Android UI](app/src/main) · [Agent](core/agent) · [Models](core/model) · [Providers](core/llm) · [Auth](core/auth) · [Tools](core/tools) · [Root](core/root) · [Storage](core/data)

DroidRig is an independent project licensed under [Apache 2.0](LICENSE). Provider names and logos belong to their respective owners.
