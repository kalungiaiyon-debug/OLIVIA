# Olivia deployment

Olivia is a small Python web app. The included Render configuration runs it as a 24/7 web service.

## Use Olivia across devices

Olivia can be installed from its HTTPS website as a web app on Android, iPhone/iPad, and desktop browsers. Open the deployed site on each device and use the browser's **Install app** or **Add to Home Screen** option. Sign in with the same private access code on each device.

Set `OLIVIA_ACCESS_CODE` in the Render dashboard to a long, unique passphrase and redeploy. Anyone with this shared code can access Olivia, so do not share it. Sign-in lasts up to 30 days while the service stays running; a service restart or redeploy signs devices out. The **Lock** button signs that device out.

This first step does not sync conversation history: Olivia currently does not save chats. Cloud-synced history and preferences need a persistent database and will be a later setup step. The app shell may load offline after installation, but sending messages still requires an internet connection.

On supported browsers, tap **Enable “Hey Olivia”** to use foreground wake-phrase listening. Keep the Olivia page open and visible, allow microphone access, say “Hey Olivia” followed by a request, or say “Hey Olivia” and then speak the request. Listening stops when the app is locked or sent to the background. Browser speech recognition availability and language support vary by device; the browser may process microphone audio using its speech service. This is not an always-on Android wake service.

## Native Android app

The Android client is in `android/`. It connects to the same HTTPS Olivia service, asks for the private access code without saving it, and supports chat, optional spoken replies using the **Speak** button, tap-to-talk, and an opt-in foreground-only **Hands-free** mode. While Olivia is open, you can say “Hey Olivia” and commands such as “switch to hands-free,” “turn hands-free off,” “open WhatsApp,” “set a timer for 10 minutes,” or “volume up.” To prepare a WhatsApp draft, say “WhatsApp message to” followed by an international phone number, speak the message, then say “confirm draft”; Olivia opens WhatsApp with the text filled in but does not send it. To call, say “call” followed by a phone number and then say “confirm call”; the first call also requires Android's phone permission, and Android may still show its SIM chooser. Replies are silent unless you tap **Speak**.

On Android 10 and later, **Tasks > Set Olivia as device assistant** asks Android to make Olivia the system assistant. The voice-interaction service declares both its session and speech-recognition services, which Android requires when identifying assistant candidates. If accepted, use the phone's configured assistant button/gesture to open Olivia; she starts listening after the normal microphone permission is granted. Selecting Olivia as the device assistant does not by itself enable a custom “Hey Olivia” hotword while the app is closed, and manufacturer support for assistant gestures varies. Olivia does not request screen-assist data from the app that was open before invocation.

The **Tasks** menu can also open installed apps or websites, prepare alarms and timers, open a calendar event form where you can set a reminder, prepare an SMS, open a number in the dialer, and let you choose a file to open. It includes battery and time readouts, Internet and Bluetooth settings, brightness controls (after Android's special modify-settings approval), online music hand-off, local music/photo pickers, a Home-screen shortcut, and **Device compatibility and setup**. The setup panel detects the actual manufacturer, model, Android release/API, assistant-role state, microphone/notification permissions, and battery-optimization status. It offers the assistant-role request and Android's app settings; manufacturer tips are shown for Samsung and Infinix devices. These checks guide the user but do not grant privileges or bypass battery restrictions. In chat, typed commands such as “open WhatsApp,” “play jazz,” “show a photo,” “increase brightness,” or “battery status” run locally; voice commands support the same actions. Android requires you to approve radio changes in Settings, and does not let ordinary apps force-close other apps; say “go home” instead. When Olivia recognizes “Hey Olivia,” a smile appears briefly. Actions use Android's own screens and permissions. Olivia does not read or control arbitrary screens in other apps. A general Accessibility Service would expose screen content and app controls; Android reserves that mechanism for assistive-technology use, so it is not enabled here.

The **Background listening** button is an optional, user-started microphone foreground service. It asks for microphone access and, on Android 13+, notification permission; it keeps a persistent notification with a **Stop listening** action. Android and phone manufacturers may stop or restrict it, and speech recognition may use the selected Android provider. When the service hears “Hey Olivia,” it updates the notification; tap it to open Olivia and continue. Android restricts apps from launching screens unexpectedly from the background, so this is not a silent Siri-style hotword or a guarantee of uninterrupted listening.

To get an installable debug APK, push the Android project to GitHub. Open the repository's **Actions** tab, choose **Build Olivia Android APK**, and click **Run workflow**. When the workflow completes, open its run and download the **Olivia-android-debug** artifact. Extract the ZIP, copy `app-debug.apk` to your Android phone, and install it. Android may ask you to allow installs from that source.

At first launch, enter the HTTPS Render service URL (for example `https://your-service.onrender.com`) and the same private access code used on the web app. To build locally, open the `android/` folder in Android Studio and install Android SDK Platform 35 when prompted.

## Deploy on Render

1. Push this folder to a GitHub repository.
2. In Render, choose **New > Blueprint** and select the repository.
3. Render reads `render.yaml` and creates the web service.
4. Set `GEMINI_API_KEY` and `OLIVIA_ACCESS_CODE` in the Render dashboard. Do not commit either value.
5. Deploy and open the generated `https://...onrender.com` URL.

The cloud deployment uses Gemini's OpenAI-compatible API because the local Ollama process at `127.0.0.1:11434` is not available inside a normal cloud web service. The Render blueprint configures Gemini's chat completions endpoint and the fast `gemini-3.5-flash-lite` model with minimal reasoning effort for quick everyday replies. Older `OLIVIA_MODEL` dashboard values are ignored for Google's Gemini endpoint, so they cannot override the configured `GEMINI_MODEL`. If you already deployed Olivia, add `GEMINI_API_KEY` (or use `OPENAI_API_KEY`) in the Render environment settings, then redeploy. Keep the key private.

## Background image

The selected background is bundled at `assets/olivia-background.jpeg`, so the same image is used locally and on Render. You can override it with `OLIVIA_WEB_BACKGROUND_IMAGE` when needed.

## Local run

```powershell
$env:OLIVIA_PROVIDER = "ollama"
$env:OLIVIA_MODEL = "llama3.2:1b"
$env:OLIVIA_ACCESS_CODE = "use-a-long-private-passphrase"
python olivia_bridge.py
```
