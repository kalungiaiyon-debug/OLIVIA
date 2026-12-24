package com.olivia.assistant;

import android.Manifest;
import android.app.AlertDialog;
import android.app.Activity;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.telephony.PhoneNumberUtils;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.CookieStore;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.Date;
import java.util.Collections;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    static final String PREFS = "olivia_settings";
    private static final String PREF_URL = "service_url";
    static final String PREF_ASSISTANT_TOKEN = "assistant_launch_token";
    private static final int REQUEST_AUDIO = 41;
    private static final int REQUEST_OPEN_FILE = 42;
    private static final int REQUEST_CALL = 43;
    private static final int REQUEST_ASSISTANT_ROLE = 44;
    private static final int REQUEST_OPEN_AUDIO = 45;
    private static final int REQUEST_OPEN_IMAGE = 46;
    private static final int REQUEST_BRIGHTNESS_SETTINGS = 47;
    private static final int REQUEST_BACKGROUND_AUDIO = 48;
    private static final int REQUEST_BACKGROUND_NOTIFICATIONS = 49;
    static final String EXTRA_START_VOICE_TOKEN = "com.olivia.assistant.START_VOICE_TOKEN";
    static final String EXTRA_WAKE_DETECTED = "com.olivia.assistant.WAKE_DETECTED";
    static final String PREF_BACKGROUND_WAKE_ENABLED = "background_wake_enabled";
    static final String PREF_BACKGROUND_WAKE_ERROR = "background_wake_error";
    private static final int INK = Color.rgb(29, 41, 34);
    private static final int MUTED = Color.rgb(100, 113, 104);
    private static final int ACCENT = Color.rgb(232, 107, 71);
    private static final int PAGE = Color.rgb(245, 244, 239);

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final ArrayList<ChatRow> chat = new ArrayList<>();
    private CookieManager cookies;
    private SharedPreferences preferences;
    private LinearLayout root;
    private LinearLayout messageList;
    private ScrollView messageScroll;
    private EditText serviceUrlInput;
    private EditText accessCodeInput;
    private EditText composer;
    private TextView status;
    private Button sendButton;
    private Button voiceButton;
    private Button wakeButton;
    private Button speakButton;
    private Button tasksButton;
    private Button lockButton;
    private Button backgroundWakeButton;
    private TextView wakeFace;
    private SpeechRecognizer recognizer;
    private TextToSpeech speech;
    private String baseUrl = "";
    private String pendingSpeech;
    private String pendingActionPrompt;
    private String pendingCallNumber;
    private String pendingWhatsAppNumber;
    private String pendingWhatsAppMessage;
    private String spokenResponse;
    private boolean foreground;
    private boolean wakeEnabled;
    private boolean awaitingWakeCommand;
    private boolean listening;
    private boolean sending;
    private boolean speaking;
    private boolean speechReady;
    private boolean startVoiceOnNextChat;
    private boolean startWakeSmileOnNextChat;
    private boolean awaitingCallConfirmation;
    private boolean awaitingCallPermission;
    private boolean awaitingWhatsAppMessage;
    private boolean awaitingWhatsAppConfirmation;
    private Boolean pendingBrightnessIncrease;
    private boolean pendingBrightnessVoiceReply;
    private final Runnable hideWakeFace = () -> {
        if (wakeFace != null) wakeFace.setVisibility(View.GONE);
    };
    private final Runnable wakeRestart = () -> {
        if (wakeEnabled && !awaitingCallPermission && foreground && !sending && !speaking) startListening();
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(39, 52, 44));
        getWindow().setNavigationBarColor(Color.rgb(39, 52, 44));
        cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        java.net.CookieHandler.setDefault(cookies);
        preferences = getSharedPreferences(PREFS, MODE_PRIVATE);
        startVoiceOnNextChat = consumeAssistantVoiceToken(getIntent());
        startWakeSmileOnNextChat = getIntent().getBooleanExtra(EXTRA_WAKE_DETECTED, false);
        baseUrl = preferences.getString(PREF_URL, "");
        speech = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                speechReady = true;
                speech.setLanguage(Locale.getDefault());
                if (pendingSpeech != null) {
                    String text = pendingSpeech;
                    pendingSpeech = null;
                    speakReply(text);
                } else if (pendingActionPrompt != null) {
                    String prompt = pendingActionPrompt;
                    pendingActionPrompt = null;
                    speakActionPrompt(prompt);
                }
            } else {
                speaking = false;
                if (pendingActionPrompt != null) {
                    pendingActionPrompt = null;
                    cancelPendingVoiceAction("Speech output isn't available, so no action was taken.");
                }
                resumeListeningAfterSpeech();
            }
        });
        speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String utteranceId) {
                speaking = true;
            }

            @Override
            public void onDone(String utteranceId) {
                main.post(() -> {
                    speaking = false;
                    resumeListeningAfterSpeech();
                });
            }

            @Override
            public void onError(String utteranceId) {
                main.post(() -> {
                    speaking = false;
                    if ("olivia-action-confirmation".equals(utteranceId)) {
                        cancelPendingVoiceAction("I couldn't read the confirmation. No action was taken.");
                    } else {
                        resumeListeningAfterSpeech();
                    }
                });
            }
        });

        if (baseUrl.isEmpty()) {
            showLogin("");
        } else {
            checkSession();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        if (startVoiceOnNextChat && composer != null) {
            main.postDelayed(this::startAssistantVoiceInput, 250);
        }
        if (wakeEnabled && !awaitingCallPermission) restartWakeListening();
        updateBackgroundWakeUi();
        reportBackgroundWakeErrorIfAny();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (consumeAssistantVoiceToken(intent)) {
            startVoiceOnNextChat = true;
            startWakeSmileOnNextChat = intent.getBooleanExtra(EXTRA_WAKE_DETECTED, false);
            if (startWakeSmileOnNextChat && wakeFace != null) {
                showWakeSmile();
                startWakeSmileOnNextChat = false;
            }
            if (composer != null) main.postDelayed(this::startAssistantVoiceInput, 250);
        }
    }

    private boolean consumeAssistantVoiceToken(Intent intent) {
        String supplied = intent.getStringExtra(EXTRA_START_VOICE_TOKEN);
        String expected = preferences.getString(PREF_ASSISTANT_TOKEN, null);
        if (supplied == null || expected == null || !expected.equals(supplied)) return false;
        preferences.edit().remove(PREF_ASSISTANT_TOKEN).apply();
        stopService(new Intent(this, OliviaBackgroundWakeService.class));
        return true;
    }

    @Override
    protected void onPause() {
        foreground = false;
        main.removeCallbacks(wakeRestart);
        stopRecognition();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopRecognition();
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        if (speech != null) {
            speech.stop();
            speech.shutdown();
        }
        network.shutdownNow();
        super.onDestroy();
    }

    private void showLogin(String message) {
        wakeEnabled = false;
        awaitingWakeCommand = false;
        clearPendingVoiceAction();
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(24), dp(28), dp(24), dp(28));
        root.setBackgroundColor(PAGE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(26), dp(24), dp(24));
        card.setBackground(rounded(Color.WHITE, dp(22)));
        root.addView(card, new LinearLayout.LayoutParams(-1, -2));

        TextView title = text("Olivia", 32, INK);
        title.setTypeface(Typeface.SERIF, Typeface.BOLD);
        card.addView(title);
        card.addView(text("Connect to your Olivia service and sign in.", 15, MUTED));

        serviceUrlInput = new EditText(this);
        serviceUrlInput.setSingleLine(true);
        serviceUrlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        serviceUrlInput.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        serviceUrlInput.setHint("https://your-service.onrender.com");
        serviceUrlInput.setText(baseUrl);
        serviceUrlInput.setContentDescription("Olivia service website address");
        addLoginField(card, "Olivia server URL", serviceUrlInput);

        accessCodeInput = new EditText(this);
        accessCodeInput.setSingleLine(true);
        accessCodeInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        accessCodeInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        accessCodeInput.setHint("Private access code");
        accessCodeInput.setContentDescription("Private access code");
        addLoginField(card, "Access code", accessCodeInput);

        TextView error = text(message, 14, Color.rgb(163, 49, 44));
        card.addView(error, marginParams(-1, -2, 0, dp(7), 0, dp(7)));
        Button connect = button("Connect to Olivia");
        card.addView(connect, marginParams(-1, dp(48), 0, dp(4), 0, dp(8)));
        connect.setOnClickListener(view -> login(connect, error));

        TextView privacy = text("The server URL is saved on this device. Your access code is not saved.", 12, MUTED);
        card.addView(privacy);
        setContentView(root);
    }

    private void addLoginField(LinearLayout parent, String label, EditText field) {
        TextView caption = text(label, 13, MUTED);
        parent.addView(caption, marginParams(-1, -2, 0, dp(16), 0, 0));
        field.setTextColor(INK);
        field.setPadding(dp(12), dp(8), dp(12), dp(8));
        field.setBackground(rounded(Color.rgb(250, 250, 248), dp(10)));
        parent.addView(field, marginParams(-1, dp(52), 0, dp(5), 0, dp(12)));
    }

    private void login(Button connect, TextView error) {
        String enteredUrl = serviceUrlInput.getText().toString().trim();
        String code = accessCodeInput.getText().toString();
        try {
            baseUrl = validateBaseUrl(enteredUrl);
        } catch (IllegalArgumentException ex) {
            error.setText(ex.getMessage());
            return;
        }
        if (code.isEmpty()) {
            error.setText("Enter your private access code.");
            return;
        }
        connect.setEnabled(false);
        error.setText("Connecting…");
        network.execute(() -> {
            try {
                request("/api/login", "POST", new JSONObject().put("access_code", code));
                JSONObject session = request("/api/session", "GET", null);
                if (!session.optBoolean("authenticated")) {
                    throw new ApiException("Sign-in was not confirmed by Olivia.");
                }
                preferences.edit().putString(PREF_URL, baseUrl).apply();
                main.post(() -> {
                    accessCodeInput.setText("");
                    chat.clear();
                    spokenResponse = null;
                    showChat();
                });
            } catch (Exception ex) {
                main.post(() -> {
                    connect.setEnabled(true);
                    error.setText(displayError(ex));
                });
            }
        });
    }

    private void checkSession() {
        network.execute(() -> {
            try {
                JSONObject session = request("/api/session", "GET", null);
                main.post(() -> {
                    if (session.optBoolean("authenticated")) showChat();
                    else showLogin("");
                });
            } catch (Exception ex) {
                main.post(() -> showLogin("Could not connect: " + displayError(ex)));
            }
        });
    }

    private void showChat() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(10), dp(16), dp(10));
        root.setBackgroundColor(PAGE);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Olivia", 25, INK);
        title.setTypeface(Typeface.SERIF, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        speakButton = button("Speak");
        speakButton.setContentDescription("Read the latest reply aloud");
        speakButton.setEnabled(spokenResponse != null);
        header.addView(speakButton, marginParams(-2, dp(44), 0, 0, dp(8), 0));
        speakButton.setOnClickListener(view -> {
            if (spokenResponse != null) speakReply(spokenResponse);
        });
        tasksButton = button("Tasks");
        tasksButton.setContentDescription("Open Android device tasks");
        header.addView(tasksButton, marginParams(-2, dp(44), 0, 0, dp(8), 0));
        tasksButton.setOnClickListener(view -> showDeviceTasks());
        lockButton = button("Lock");
        header.addView(lockButton);
        lockButton.setOnClickListener(view -> logout());
        root.addView(header, marginParams(-1, -2, 0, 0, 0, dp(10)));

        status = text("Ready to chat", 13, MUTED);
        root.addView(status, marginParams(-1, -2, 0, 0, 0, dp(8)));

        wakeFace = text("😊", 44, INK);
        wakeFace.setGravity(Gravity.CENTER);
        wakeFace.setContentDescription("Olivia heard the wake phrase");
        wakeFace.setVisibility(View.GONE);
        root.addView(wakeFace, marginParams(-1, dp(64), 0, 0, 0, dp(4)));

        messageScroll = new ScrollView(this);
        messageList = new LinearLayout(this);
        messageList.setOrientation(LinearLayout.VERTICAL);
        messageList.setPadding(dp(4), dp(8), dp(4), dp(8));
        messageScroll.addView(messageList);
        root.addView(messageScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        if (chat.isEmpty()) {
            addBubble("assistant", "A calm place to think things through. What’s on your mind?");
        } else {
            for (ChatRow row : chat) addBubble(row.role, row.text);
        }

        LinearLayout voiceControls = new LinearLayout(this);
        voiceControls.setGravity(Gravity.CENTER_VERTICAL);
        wakeButton = button("Enable “Hey Olivia”");
        voiceControls.addView(wakeButton, new LinearLayout.LayoutParams(0, dp(44), 1));
        wakeButton.setOnClickListener(view -> toggleWakeMode());
        voiceButton = button("Talk");
        voiceControls.addView(voiceButton, marginParams(dp(82), dp(44), dp(8), 0, 0, 0));
        voiceButton.setOnClickListener(view -> startTapToTalk());
        root.addView(voiceControls, marginParams(-1, -2, 0, dp(8), 0, dp(6)));

        backgroundWakeButton = button("Background listening: off");
        backgroundWakeButton.setContentDescription(
                "Start optional background wake listening with a persistent microphone notification");
        backgroundWakeButton.setOnClickListener(view -> toggleBackgroundWakeService());
        root.addView(backgroundWakeButton, marginParams(-1, dp(42), 0, 0, 0, dp(8)));

        LinearLayout composerRow = new LinearLayout(this);
        composerRow.setGravity(Gravity.CENTER_VERTICAL);
        composer = new EditText(this);
        composer.setMinLines(1);
        composer.setMaxLines(4);
        composer.setHint("Message Olivia…");
        composer.setTextColor(INK);
        composer.setBackground(rounded(Color.WHITE, dp(14)));
        composer.setPadding(dp(13), dp(10), dp(13), dp(10));
        composerRow.addView(composer, new LinearLayout.LayoutParams(0, -2, 1));
        sendButton = button("Send");
        composerRow.addView(sendButton, marginParams(dp(76), dp(48), dp(8), 0, 0, 0));
        sendButton.setOnClickListener(view -> sendMessage(composer.getText().toString()));
        composer.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendMessage(composer.getText().toString());
                return true;
            }
            return false;
        });
        root.addView(composerRow);
        setContentView(root);
        updateWakeUi();
        updateBackgroundWakeUi();
        if (startWakeSmileOnNextChat) {
            showWakeSmile();
            startWakeSmileOnNextChat = false;
        }
        if (startVoiceOnNextChat) main.postDelayed(this::startAssistantVoiceInput, 250);
    }

    private void showDeviceTasks() {
        String[] tasks = {
                "Open an app or website",
                "Set an alarm",
                "Set a timer",
                "Create a calendar event or reminder",
                "Prepare a text message",
                "Open the phone dialer",
                "Choose and open a file",
                "Prepare a WhatsApp message",
                "Set Olivia as device assistant",
                "Read battery status",
                "Tell the time",
                "Internet and Wi-Fi settings",
                "Bluetooth settings",
                "Increase brightness",
                "Decrease brightness",
                "Play music online",
                "Choose local music",
                "Show a photo",
                "Go to Home screen",
                "Device compatibility and setup"
        };
        new AlertDialog.Builder(this)
                .setTitle("What should Olivia do?")
                .setItems(tasks, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            promptToOpenAppOrWebsite();
                            break;
                        case 1:
                            promptToSetAlarm();
                            break;
                        case 2:
                            promptToSetTimer();
                            break;
                        case 3:
                            promptToCreateCalendarEvent();
                            break;
                        case 4:
                            promptToPrepareText();
                            break;
                        case 5:
                            promptToOpenDialer();
                            break;
                        case 6:
                            confirm("Choose a file", "Android will let you choose a file and an installed app to open it. Olivia only gets access to the file you select.", this::chooseFile);
                            break;
                        case 7:
                            promptToPrepareWhatsApp();
                            break;
                        case 8:
                            requestAssistantRole();
                            break;
                        case 9:
                            reportDeviceInfo(readBatteryStatus(), false);
                            break;
                        case 10:
                            reportDeviceInfo("It is " + DateFormat.getTimeFormat(this).format(new Date()) + ".", false);
                            break;
                        case 11:
                            openInternetSettings();
                            break;
                        case 12:
                            openBluetoothSettings();
                            break;
                        case 13:
                            adjustBrightness(true, false);
                            break;
                        case 14:
                            adjustBrightness(false, false);
                            break;
                        case 15:
                            playOnlineMusic("");
                            break;
                        case 16:
                            chooseDocument("audio/*", REQUEST_OPEN_AUDIO);
                            break;
                        case 17:
                            chooseDocument("image/*", REQUEST_OPEN_IMAGE);
                            break;
                        case 18:
                            goToHomeScreen();
                            break;
                        case 19:
                            showDeviceSetup();
                            break;
                        default:
                            break;
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void requestAssistantRole() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            showMessage("Android's assistant role requires Android 10 or later.");
            return;
        }
        RoleManager roleManager = getSystemService(RoleManager.class);
        if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
            showMessage("This Android version doesn't offer the assistant app role.");
            return;
        }
        if (roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
            showMessage("Olivia is already the device assistant. Use your phone's assistant gesture to open it. This does not enable a custom wake word.");
            return;
        }
        confirm("Set Olivia as device assistant?",
                "This replaces your current assistant for the system assistant gesture. Android will ask you to approve the change. It does not enable “Hey Olivia” while the app is closed.",
                () -> {
                    try {
                        startActivityForResult(
                                roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT),
                                REQUEST_ASSISTANT_ROLE);
                    } catch (android.content.ActivityNotFoundException | SecurityException ex) {
                        showMessage("Android couldn't open the assistant-role settings.");
                    }
                });
    }

    private void showDeviceSetup() {
        String manufacturer = Build.MANUFACTURER == null ? "Unknown" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "Unknown model" : Build.MODEL.trim();
        StringBuilder report = new StringBuilder()
                .append("Detected device: ").append(manufacturer).append(' ').append(model)
                .append("\nAndroid ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n\n");

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                report.append("System assistant: this Android build doesn't offer the assistant role.\n");
            } else if (roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                report.append("System assistant: Olivia is selected.\n");
            } else {
                report.append("System assistant: Olivia isn't selected yet.\n");
            }
        } else {
            report.append("System assistant: Android 10 or later is required.\n");
        }

        boolean microphoneGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        report.append("Microphone permission: ")
                .append(microphoneGranted ? "allowed" : "not granted").append('\n');

        boolean notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        boolean notificationsEnabled = notificationManager != null && notificationManager.areNotificationsEnabled();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notificationManager != null) {
            android.app.NotificationChannel wakeChannel =
                    notificationManager.getNotificationChannel(OliviaBackgroundWakeService.CHANNEL_ID);
            if (wakeChannel != null && wakeChannel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                notificationsEnabled = false;
            }
        }
        report.append("Notifications: ")
                .append(!notificationsGranted ? "permission not granted"
                        : notificationsEnabled ? "enabled" : "disabled in Android settings")
                .append('\n');

        PowerManager powerManager = getSystemService(PowerManager.class);
        if (powerManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            report.append("Battery optimization: ")
                    .append(powerManager.isIgnoringBatteryOptimizations(getPackageName())
                            ? "not restricted for Olivia"
                            : "active; Android may limit background listening")
                    .append('\n');
        }
        report.append("Background listener: ")
                .append(preferences.getBoolean(PREF_BACKGROUND_WAKE_ENABLED, false)
                        ? "requested on; check its notification to confirm it's still running."
                        : "off").append("\n\n")
                .append(getManufacturerSetupGuidance(manufacturer));

        new AlertDialog.Builder(this)
                .setTitle("Olivia on this device")
                .setMessage(report.toString())
                .setNegativeButton("Done", null)
                .setNeutralButton("Set assistant", (dialog, which) -> requestAssistantRole())
                .setPositiveButton("App & battery settings", (dialog, which) -> openOliviaAppSettings())
                .show();
    }

    private String getManufacturerSetupGuidance(String manufacturer) {
        String normalized = manufacturer.toLowerCase(Locale.ROOT);
        if (normalized.contains("samsung")) {
            return "Samsung tip: in App & battery settings, set Olivia's battery use to Unrestricted if available. Also check Battery > Background usage limits and keep Olivia out of Sleeping apps.";
        }
        if (normalized.contains("infinix") || normalized.contains("transsion")) {
            return "Infinix tip: in App & battery settings, allow background activity. If your XOS version offers Auto-start or app launch controls, allow Olivia there too.";
        }
        return "Device tip: review Olivia's battery and background-activity options in App & battery settings. The names vary by Android version and manufacturer.";
    }

    private void openOliviaAppSettings() {
        Intent settings = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()));
        launchExternal(settings, "Android couldn't open Olivia's app settings.");
    }

    private void promptToOpenAppOrWebsite() {
        promptForText("Open an app or website", "App name or website address", InputType.TYPE_CLASS_TEXT, value -> {
            String target = value.trim();
            if (target.isEmpty()) {
                showMessage("Enter an app name or website address.");
                return;
            }
            if (looksLikeWebsite(target)) {
                openWebsite(target);
            } else {
                findAndOpenApp(target);
            }
        });
    }

    private boolean looksLikeWebsite(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://")
                || (!value.contains(" ") && value.contains("."));
    }

    private void openWebsite(String value) {
        Uri uri;
        try {
            String address = value.contains("://") ? value : "https://" + value;
            uri = Uri.parse(address);
        } catch (IllegalArgumentException ex) {
            showMessage("Enter a valid website address using http or https.");
            return;
        }
        String scheme = uri.getScheme();
        if (uri.getHost() == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            showMessage("Enter a valid website address using http or https.");
            return;
        }
        confirm("Open website?", "Open " + uri.getHost() + " in your browser?", () -> {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            launchExternal(intent, "No browser app is available to open this website.");
        });
    }

    private void findAndOpenApp(String query) {
        Intent launcherQuery = new Intent(Intent.ACTION_MAIN);
        launcherQuery.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> installed = getPackageManager().queryIntentActivities(
                launcherQuery, PackageManager.MATCH_DEFAULT_ONLY);
        String normalized = query.toLowerCase(Locale.ROOT);
        List<ResolveInfo> matches = new java.util.ArrayList<>();
        for (ResolveInfo app : installed) {
            if (app.activityInfo == null || getPackageName().equals(app.activityInfo.packageName)) continue;
            CharSequence label = app.loadLabel(getPackageManager());
            if (label != null && label.toString().toLowerCase(Locale.ROOT).contains(normalized)) {
                matches.add(app);
            }
        }
        Collections.sort(matches, (left, right) ->
                left.loadLabel(getPackageManager()).toString()
                        .compareToIgnoreCase(right.loadLabel(getPackageManager()).toString()));
        if (matches.isEmpty()) {
            showMessage("I couldn't find an installed app matching “" + query + "”.");
            return;
        }
        if (matches.size() == 1) {
            confirmLaunchApp(matches.get(0));
            return;
        }
        CharSequence[] labels = new CharSequence[matches.size()];
        for (int i = 0; i < matches.size(); i++) labels[i] = matches.get(i).loadLabel(getPackageManager());
        new AlertDialog.Builder(this)
                .setTitle("Choose an app")
                .setItems(labels, (dialog, which) -> confirmLaunchApp(matches.get(which)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmLaunchApp(ResolveInfo app) {
        String label = app.loadLabel(getPackageManager()).toString();
        confirm("Open app?", "Open " + label + "?", () -> {
            Intent launch = new Intent(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.setClassName(app.activityInfo.packageName, app.activityInfo.name);
            launchExternal(launch, "Android couldn't open " + label + ".");
        });
    }

    private void promptToSetAlarm() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        TimePickerDialog picker = new TimePickerDialog(
                this,
                (view, hour, minute) -> {
                    String time = String.format(Locale.getDefault(), "%02d:%02d", hour, minute);
                    confirm("Set an alarm?", "Open your alarm app to review and save an alarm for " + time + "?", () -> {
                        Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM)
                                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                                .putExtra(AlarmClock.EXTRA_MESSAGE, "Olivia alarm")
                                .putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                        launchExternal(intent, "No compatible alarm app is available.");
                    });
                },
                now.get(java.util.Calendar.HOUR_OF_DAY),
                now.get(java.util.Calendar.MINUTE),
                android.text.format.DateFormat.is24HourFormat(this));
        picker.setTitle("Choose alarm time");
        picker.show();
    }

    private void promptToSetTimer() {
        NumberPicker minutes = new NumberPicker(this);
        minutes.setMinValue(1);
        minutes.setMaxValue(180);
        minutes.setValue(5);
        LinearLayout content = new LinearLayout(this);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(20), dp(8), dp(20), dp(8));
        TextView label = text("Minutes", 16, INK);
        content.addView(minutes, marginParams(dp(90), -2, 0, 0, dp(12), 0));
        content.addView(label);
        new AlertDialog.Builder(this)
                .setTitle("Choose timer duration")
                .setView(content)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> {
                    int duration = minutes.getValue();
                    confirm("Set a timer?", "Open your clock app to review and start a " + duration + "-minute timer?", () -> {
                        Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER)
                                .putExtra(AlarmClock.EXTRA_LENGTH, duration * 60)
                                .putExtra(AlarmClock.EXTRA_MESSAGE, "Olivia timer")
                                .putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                        launchExternal(intent, "No compatible clock app is available.");
                    });
                })
                .show();
    }

    private void promptToCreateCalendarEvent() {
        promptForText("New calendar event", "Event title", InputType.TYPE_CLASS_TEXT, title -> {
            String eventTitle = title.trim();
            if (eventTitle.isEmpty()) {
                showMessage("Enter an event title.");
                return;
            }
            confirm("Review calendar event?", "Open your calendar to review the event “" + eventTitle
                    + "” and choose its date, time, and reminder?", () -> {
                Intent intent = new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, eventTitle);
                launchExternal(intent, "No compatible calendar app is available.");
            });
        });
    }

    private void promptToPrepareText() {
        EditText number = inputField("Phone number", InputType.TYPE_CLASS_PHONE);
        EditText message = inputField("Message", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout content = verticalForm(number, message);
        new AlertDialog.Builder(this)
                .setTitle("Prepare a text")
                .setView(content)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> {
                    String recipient = number.getText().toString().trim();
                    String body = message.getText().toString().trim();
                    if (recipient.isEmpty() || body.isEmpty()) {
                        showMessage("Enter both a phone number and a message.");
                        return;
                    }
                    confirm("Review text before sending", "Open your messaging app with this message to "
                            + recipient + ":\n\n" + body + "\n\nOlivia will not send it. Review it and tap Send in your messaging app.", () -> {
                        Uri destination = Uri.fromParts("smsto", recipient, null);
                        Intent intent = new Intent(Intent.ACTION_SENDTO, destination)
                                .putExtra("sms_body", body);
                        launchExternal(intent, "No compatible messaging app is available.");
                    });
                })
                .show();
    }

    private void promptToPrepareWhatsApp() {
        EditText number = inputField("WhatsApp number with country code", InputType.TYPE_CLASS_PHONE);
        EditText message = inputField("Message", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout content = verticalForm(number, message);
        new AlertDialog.Builder(this)
                .setTitle("Prepare a WhatsApp message")
                .setView(content)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> {
                    String recipient = normalizeWhatsAppNumber(number.getText().toString());
                    String body = message.getText().toString().trim();
                    if (recipient == null || body.isEmpty()) {
                        showMessage("Enter a valid WhatsApp number with country code and a message.");
                        return;
                    }
                    confirm("Review WhatsApp draft", "Open WhatsApp with this message drafted. It will not be sent until you tap Send:\n\n"
                            + body, () -> openWhatsAppDraft(recipient, body));
                })
                .show();
    }

    private String normalizeWhatsAppNumber(String value) {
        String digits = value.replaceAll("[^0-9]", "");
        return digits.length() >= 8 && digits.length() <= 15 ? digits : null;
    }

    private void openWhatsAppDraft(String number, String message) {
        String whatsappPackage = getPackageManager().getLaunchIntentForPackage("com.whatsapp") != null
                ? "com.whatsapp"
                : getPackageManager().getLaunchIntentForPackage("com.whatsapp.w4b") != null
                ? "com.whatsapp.w4b"
                : null;
        if (whatsappPackage == null) {
            showMessage("Install WhatsApp or WhatsApp Business to open this draft.");
            return;
        }
        Uri uri = Uri.parse("https://wa.me/" + number + "?text=" + Uri.encode(message));
        launchExternal(new Intent(Intent.ACTION_VIEW, uri).setPackage(whatsappPackage),
                "No browser or WhatsApp app is available to open this draft.");
    }

    private void promptToOpenDialer() {
        promptForText("Open phone dialer", "Phone number", InputType.TYPE_CLASS_PHONE, number -> {
            String destination = number.trim();
            if (destination.isEmpty()) {
                showMessage("Enter a phone number.");
                return;
            }
            confirm("Review call?", "Open the dialer with " + destination + " ready. You must tap Call yourself.", () -> {
                Intent intent = new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", destination, null));
                launchExternal(intent, "No phone dialer is available.");
            });
        });
    }

    private void chooseFile() {
        chooseDocument("*/*", REQUEST_OPEN_FILE);
    }

    private void chooseDocument(String mimeType, int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mimeType);
        try {
            startActivityForResult(intent, requestCode);
        } catch (android.content.ActivityNotFoundException ex) {
            showMessage("No Android file picker is available.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ASSISTANT_ROLE) {
            RoleManager roleManager = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? getSystemService(RoleManager.class) : null;
            boolean isAssistant = roleManager != null
                    && roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT);
            showMessage(isAssistant
                    ? "Olivia is now the device assistant. Use your phone's assistant gesture to launch her; the app will ask for microphone permission if needed. Custom “Hey Olivia” listening still works only while Olivia is open."
                    : "No assistant change was made.");
            return;
        }
        if (requestCode == REQUEST_BRIGHTNESS_SETTINGS) {
            Boolean increase = pendingBrightnessIncrease;
            boolean fromVoice = pendingBrightnessVoiceReply;
            pendingBrightnessIncrease = null;
            pendingBrightnessVoiceReply = false;
            if (increase != null) {
                if (Settings.System.canWrite(this)) adjustBrightness(increase, fromVoice);
                else reportDeviceInfo("Brightness permission was not granted.", fromVoice);
            }
            return;
        }
        if ((requestCode != REQUEST_OPEN_FILE && requestCode != REQUEST_OPEN_AUDIO
                && requestCode != REQUEST_OPEN_IMAGE) || resultCode != RESULT_OK
                || data == null || data.getData() == null) return;
        Uri selectedFile = data.getData();
        Intent open = new Intent(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        String mimeType = getContentResolver().getType(selectedFile);
        if (mimeType == null) open.setData(selectedFile);
        else open.setDataAndType(selectedFile, mimeType);
        launchExternal(open, "No installed app can open that file type.");
    }

    private void promptForText(String title, String hint, int inputType, java.util.function.Consumer<String> onSubmit) {
        EditText field = inputField(hint, inputType);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(field)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> onSubmit.accept(field.getText().toString()))
                .show();
    }

    private EditText inputField(String hint, int inputType) {
        EditText field = new EditText(this);
        field.setSingleLine(false);
        field.setInputType(inputType);
        field.setHint(hint);
        field.setTextColor(INK);
        field.setPadding(dp(12), dp(8), dp(12), dp(8));
        return field;
    }

    private LinearLayout verticalForm(EditText first, EditText second) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), 0);
        content.addView(first, marginParams(-1, dp(52), 0, 0, 0, dp(8)));
        content.addView(second, marginParams(-1, dp(96), 0, 0, 0, 0));
        return content;
    }

    private void confirm(String title, String message, Runnable action) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> action.run())
                .show();
    }

    private void launchExternal(Intent intent, String unavailableMessage) {
        if (intent.resolveActivity(getPackageManager()) == null) {
            showMessage(unavailableMessage);
            return;
        }
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException | SecurityException ex) {
            showMessage(unavailableMessage);
        }
    }

    private void showMessage(String message) {
        new AlertDialog.Builder(this)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    private void toggleWakeMode() {
        if (wakeEnabled) {
            wakeEnabled = false;
            awaitingWakeCommand = false;
            main.removeCallbacks(wakeRestart);
            stopRecognition();
            status.setText("Hands-free mode off.");
            updateWakeUi();
            return;
        }
        if (preferences.getBoolean(PREF_BACKGROUND_WAKE_ENABLED, false)) {
            stopBackgroundWakeService();
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.setText("Speech recognition is not available on this device.");
            return;
        }
        wakeEnabled = true;
        awaitingWakeCommand = false;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
        } else {
            startListening();
        }
        updateWakeUi();
    }

    private void startTapToTalk() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.setText("Speech recognition is not available on this device.");
            return;
        }
        if (preferences.getBoolean(PREF_BACKGROUND_WAKE_ENABLED, false)) {
            stopBackgroundWakeService();
        }
        wakeEnabled = false;
        awaitingWakeCommand = false;
        main.removeCallbacks(wakeRestart);
        stopRecognition();
        updateWakeUi();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
            return;
        }
        startListening();
    }

    private void startAssistantVoiceInput() {
        if (!startVoiceOnNextChat || composer == null || !foreground) return;
        startVoiceOnNextChat = false;
        startTapToTalk();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BACKGROUND_NOTIFICATIONS) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                toggleBackgroundWakeService();
            } else if (status != null) {
                status.setText("Notification permission is required to show background listening status.");
            }
            return;
        }
        if (requestCode == REQUEST_BACKGROUND_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                confirmBackgroundWakeStart();
            } else if (status != null) {
                status.setText("Microphone permission is required for background wake listening.");
            }
            return;
        }
        if (requestCode == REQUEST_CALL) {
            awaitingCallPermission = false;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    && pendingCallNumber != null) {
                placeCall(pendingCallNumber);
            } else {
                pendingCallNumber = null;
                if (status != null) status.setText("Call permission was not granted; no call was made.");
            }
            return;
        }
        if (requestCode != REQUEST_AUDIO) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startListening();
        } else {
            wakeEnabled = false;
            status.setText("Microphone permission is needed for hands-free listening.");
            updateWakeUi();
        }
    }

    private void toggleBackgroundWakeService() {
        if (preferences.getBoolean(PREF_BACKGROUND_WAKE_ENABLED, false)) {
            stopBackgroundWakeService();
            if (status != null) status.setText("Background wake listening stopped.");
            return;
        }
        if (hasPendingVoiceAction()) {
            showMessage("Finish or cancel the current voice action before enabling background listening.");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showMessage("Speech recognition is not available on this device.");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_BACKGROUND_NOTIFICATIONS);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_BACKGROUND_AUDIO);
            return;
        }
        confirmBackgroundWakeStart();
    }

    private void confirmBackgroundWakeStart() {
        confirm("Enable background listening?",
                "Olivia will keep the microphone active and show a persistent notification. This uses battery, speech recognition may use your device's speech provider, and Android or your phone manufacturer can pause or stop listening.",
                this::startBackgroundWakeService);
    }

    private void startBackgroundWakeService() {
        if (wakeEnabled) {
            wakeEnabled = false;
            awaitingWakeCommand = false;
            main.removeCallbacks(wakeRestart);
            stopRecognition();
            updateWakeUi();
        }
        Intent service = new Intent(this, OliviaBackgroundWakeService.class)
                .setAction(OliviaBackgroundWakeService.ACTION_START);
        try {
            preferences.edit()
                    .putBoolean(PREF_BACKGROUND_WAKE_ENABLED, true)
                    .remove(PREF_BACKGROUND_WAKE_ERROR)
                    .apply();
            startForegroundService(service);
            updateBackgroundWakeUi();
            status.setText("Starting background wake listening…");
            main.postDelayed(this::reportBackgroundWakeErrorIfAny, 1200);
        } catch (IllegalStateException ex) {
            preferences.edit().putBoolean(PREF_BACKGROUND_WAKE_ENABLED, false).apply();
            updateBackgroundWakeUi();
            status.setText("Android blocked background listening. Keep Olivia open and try again.");
        } catch (SecurityException ex) {
            preferences.edit().putBoolean(PREF_BACKGROUND_WAKE_ENABLED, false).apply();
            updateBackgroundWakeUi();
            status.setText("Android denied permission to start microphone listening.");
        }
    }

    private void stopBackgroundWakeService() {
        stopService(new Intent(this, OliviaBackgroundWakeService.class));
        if (preferences != null) {
            preferences.edit().putBoolean(PREF_BACKGROUND_WAKE_ENABLED, false).apply();
        }
        updateBackgroundWakeUi();
    }

    private void reportBackgroundWakeErrorIfAny() {
        if (preferences == null || status == null) return;
        String error = preferences.getString(PREF_BACKGROUND_WAKE_ERROR, null);
        if (error == null) return;
        preferences.edit().remove(PREF_BACKGROUND_WAKE_ERROR).apply();
        status.setText(error);
        updateBackgroundWakeUi();
    }

    private void updateBackgroundWakeUi() {
        if (backgroundWakeButton == null || preferences == null) return;
        boolean enabled = preferences.getBoolean(PREF_BACKGROUND_WAKE_ENABLED, false);
        backgroundWakeButton.setText(enabled ? "Background listening: on" : "Background listening: off");
        backgroundWakeButton.setContentDescription(enabled
                ? "Stop optional background wake listening"
                : "Start optional background wake listening with a persistent microphone notification");
    }

    private void startListening() {
        if (!foreground || sending || speaking) return;
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {
                    listening = true;
                    if (awaitingCallConfirmation || awaitingWhatsAppConfirmation) {
                        status.setText("Listening for your confirmation…");
                    } else if (awaitingWhatsAppMessage) {
                        status.setText("Listening for your WhatsApp message…");
                    } else {
                        status.setText(wakeEnabled
                                ? (awaitingWakeCommand ? "Olivia heard you. Ask your question now." : "Listening for “Hey Olivia”…")
                                : "Listening…");
                    }
                }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }
                @Override public void onEndOfSpeech() { listening = false; }
                @Override public void onError(int error) {
                    listening = false;
                    if (hasPendingVoiceAction()) {
                        cancelPendingVoiceAction(error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                                ? "Microphone permission is required for voice confirmation. No action was taken."
                                : "I couldn't hear the confirmation. No action was taken.");
                        return;
                    }
                    if (wakeEnabled && foreground && !sending) {
                        status.setText(error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                                ? "Allow microphone access to use the wake phrase."
                                : "Listening for “Hey Olivia”…");
                        restartWakeListening();
                    }
                }
                @Override public void onResults(Bundle results) {
                    listening = false;
                    ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (matches == null || matches.isEmpty()) {
                        if (hasPendingVoiceAction()) {
                            cancelPendingVoiceAction("I couldn't hear you. No action was taken.");
                        } else {
                            restartWakeListening();
                        }
                        return;
                    }
                    handleTranscript(matches.get(0));
                }
                @Override public void onPartialResults(Bundle partialResults) { }
                @Override public void onEvent(int eventType, Bundle params) { }
            });
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        try {
            recognizer.startListening(intent);
        } catch (RuntimeException ex) {
            status.setText("Could not start the microphone. Tap the voice button and retry.");
            if (wakeEnabled) restartWakeListening();
        }
    }

    private void handleTranscript(String transcript) {
        if (java.util.regex.Pattern.compile("(?i)^\\s*(?:hey\\s+)?olivia\\b").matcher(transcript).find()) {
            showWakeSmile();
        }
        if (awaitingCallConfirmation) {
            handleCallConfirmation(transcript);
            return;
        }
        if (awaitingWhatsAppMessage) {
            pendingWhatsAppMessage = transcript.trim();
            if (pendingWhatsAppMessage.isEmpty()) {
                cancelPendingVoiceAction("No message was provided.");
                return;
            }
            awaitingWhatsAppMessage = false;
            awaitingWhatsAppConfirmation = true;
            speakActionPrompt("I heard: " + pendingWhatsAppMessage
                    + ". Say confirm draft or override draft to open WhatsApp, or cancel.");
            return;
        }
        if (awaitingWhatsAppConfirmation) {
            handleWhatsAppConfirmation(transcript);
            return;
        }

        String spoken = transcript.trim();
        if (wakeEnabled) {
            if (awaitingWakeCommand) {
                awaitingWakeCommand = false;
                spoken = removeWakePhrase(spoken);
                if (spoken.isEmpty()) spoken = transcript.trim();
            } else {
                java.util.regex.Matcher wake = java.util.regex.Pattern
                        .compile("(?i)\\b(?:hey\\s+)?olivia\\b")
                        .matcher(spoken);
                if (!wake.find()) {
                    restartWakeListening();
                    return;
                }
                spoken = spoken.substring(wake.end()).replaceFirst("^[\\s,.:;!?-]+", "").trim();
                if (spoken.isEmpty()) {
                    awaitingWakeCommand = true;
                    status.setText("Olivia heard you. Ask your question now.");
                    restartWakeListening();
                    return;
                }
            }
        } else {
            spoken = removeWakePhrase(spoken);
        }

        if (handleLocalCommand(spoken, true)) return;
        composer.setText(spoken);
        sendMessage(spoken);
    }

    private String removeWakePhrase(String transcript) {
        return transcript.replaceFirst("(?i)^\\s*(?:hey\\s+)?olivia[\\s,.:;!?-]*", "").trim();
    }

    private boolean handleLocalCommand(String command, boolean fromVoice) {
        String normalized = command.toLowerCase(Locale.ROOT).replaceAll("[.!?,]+$", "").trim();
        if (!fromVoice && !isTypedDeviceCommand(normalized)) return false;
        if ((normalized.startsWith("turn ") || normalized.startsWith("switch ")
                || normalized.startsWith("enable ") || normalized.startsWith("start ")
                || normalized.startsWith("activate ") || normalized.startsWith("disable ")
                || normalized.startsWith("stop "))
                && (normalized.contains("hands-free") || normalized.contains("hands free"))) {
            boolean enable = !(normalized.contains(" off") || normalized.startsWith("disable ")
                    || normalized.startsWith("stop "));
            setHandsFreeMode(enable);
            return true;
        }

        java.util.regex.Matcher call = java.util.regex.Pattern
                .compile("(?i)^(?:please\\s+)?(?:call|phone|dial)\\s+([+0-9][0-9\\s().-]{5,})$")
                .matcher(command.trim());
        if (call.matches()) {
            beginCallConfirmation(call.group(1));
            return true;
        }

        java.util.regex.Matcher whatsapp = java.util.regex.Pattern
                .compile("(?i)^(?:please\\s+)?(?:open\\s+)?(?:send\\s+)?(?:a\\s+)?"
                        + "(?:whatsapp(?:\\s+message)?|message\\s+on\\s+whatsapp)(?:\\s+to)?\\s+"
                        + "([+0-9][0-9\\s().-]{5,})$")
                .matcher(command.trim());
        if (whatsapp.matches()) {
            String number = normalizeWhatsAppNumber(whatsapp.group(1));
            if (number == null) {
                showMessage("Say the WhatsApp number with its country code.");
                return true;
            }
            pendingWhatsAppNumber = number;
            awaitingWhatsAppMessage = true;
            speakActionPrompt("What message should I draft for " + number + "?");
            return true;
        }

        if (normalized.matches("(?:what(?:'s| is) )?(?:the )?time(?: right now)?")
                || normalized.equals("tell me the time")) {
            reportDeviceInfo("It is " + DateFormat.getTimeFormat(this).format(new Date()) + ".", fromVoice);
            return true;
        }

        if (normalized.contains("battery") || normalized.equals("how much charge is left")) {
            reportDeviceInfo(readBatteryStatus(), fromVoice);
            return true;
        }

        java.util.regex.Matcher brightness = java.util.regex.Pattern
                .compile("(?i)^(?:turn )?(up|down|increase|decrease|raise|lower) (?:the )?brightness$")
                .matcher(command.trim());
        if (brightness.matches()) {
            boolean increase = brightness.group(1).equalsIgnoreCase("up")
                    || brightness.group(1).equalsIgnoreCase("increase")
                    || brightness.group(1).equalsIgnoreCase("raise");
            adjustBrightness(increase, fromVoice);
            return true;
        }

        if (normalized.matches("(?:(?:turn|switch|toggle) )?(?:wi-?fi|internet|mobile data|cellular data)(?: (?:on|off))?")) {
            openInternetSettings();
            return true;
        }
        if (normalized.matches("(?:(?:turn|switch|toggle) )?bluetooth(?: (?:on|off))?")) {
            openBluetoothSettings();
            return true;
        }

        if (normalized.equals("play local music") || normalized.equals("play music from my phone")
                || normalized.equals("play a song from my phone")) {
            chooseDocument("audio/*", REQUEST_OPEN_AUDIO);
            return true;
        }
        if (normalized.equals("show a photo") || normalized.equals("show me a photo")
                || normalized.equals("display a photo") || normalized.equals("open a picture")) {
            chooseDocument("image/*", REQUEST_OPEN_IMAGE);
            return true;
        }
        if (normalized.equals("play music") || normalized.equals("play some music")
                || normalized.equals("play music online")) {
            playOnlineMusic("");
            return true;
        }
        java.util.regex.Matcher playMusic = java.util.regex.Pattern
                .compile("(?i)^play\\s+(.+)$")
                .matcher(command.trim());
        if (playMusic.matches()) {
            playOnlineMusic(playMusic.group(1));
            return true;
        }

        if (normalized.equals("go home") || normalized.equals("go to home screen")
                || normalized.equals("show home screen")) {
            goToHomeScreen();
            return true;
        }
        if (normalized.startsWith("close ") || normalized.startsWith("force stop ")) {
            reportDeviceInfo("Android doesn't let regular apps force-close other apps. You can say “go home” to leave the current screen.", fromVoice);
            return true;
        }

        java.util.regex.Matcher openApp = java.util.regex.Pattern
                .compile("(?i)^(?:please\\s+)?open\\s+(?:app\\s+)?(.+)$")
                .matcher(command.trim());
        if (openApp.matches()) {
            String target = openApp.group(1).trim();
            if (looksLikeWebsite(target)) openWebsiteFromVoice(target, fromVoice);
            else openAppFromVoice(target, fromVoice);
            return true;
        }

        java.util.regex.Matcher timer = java.util.regex.Pattern
                .compile("(?i)^(?:set|start)(?:\\s+a)?\\s+timer\\s+for\\s+(\\d{1,3})\\s+(seconds?|minutes?|hours?)$")
                .matcher(command.trim());
        if (timer.matches()) {
            startTimerFromVoice(Integer.parseInt(timer.group(1)), timer.group(2).toLowerCase(Locale.ROOT));
            return true;
        }

        if (normalized.matches("(?:(?:turn|set) )?(?:the )?volume (?:up|higher|down|lower)")
                || normalized.matches("(?:increase|raise|decrease|lower) (?:the )?volume")
                || normalized.matches("turn (?:up|down) (?:the )?volume")) {
            boolean increase = normalized.endsWith("up") || normalized.endsWith("higher")
                    || normalized.startsWith("increase ") || normalized.startsWith("raise ")
                    || normalized.matches("turn up .*volume");
            adjustMediaVolume(increase);
            return true;
        }
        return false;
    }

    private boolean isTypedDeviceCommand(String command) {
        return command.startsWith("open ")
                || command.startsWith("close ")
                || command.startsWith("force stop ")
                || command.contains("battery")
                || command.matches("(?:what(?:'s| is) )?(?:the )?time(?: right now)?")
                || command.equals("tell me the time")
                || command.matches("(?:turn )?(?:up|down|increase|decrease|raise|lower) (?:the )?brightness")
                || command.matches("(?:(?:turn|switch|toggle) )?(?:wi-?fi|internet|mobile data|cellular data)(?: (?:on|off))?")
                || command.matches("(?:(?:turn|switch|toggle) )?bluetooth(?: (?:on|off))?")
                || command.equals("play local music")
                || command.equals("play music from my phone")
                || command.equals("play a song from my phone")
                || command.equals("show a photo")
                || command.equals("show me a photo")
                || command.equals("display a photo")
                || command.equals("open a picture")
                || command.startsWith("play ")
                || command.equals("go home")
                || command.equals("go to home screen")
                || command.equals("show home screen")
                || command.matches("(?:(?:turn|set) )?(?:the )?volume (?:up|higher|down|lower)")
                || command.matches("(?:increase|raise|decrease|lower) (?:the )?volume")
                || command.matches("turn (?:up|down) (?:the )?volume");
    }

    private void openAppFromVoice(String query, boolean fromVoice) {
        Intent launcherQuery = new Intent(Intent.ACTION_MAIN);
        launcherQuery.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> installed = getPackageManager().queryIntentActivities(
                launcherQuery, PackageManager.MATCH_DEFAULT_ONLY);
        List<ResolveInfo> matches = new ArrayList<>();
        for (ResolveInfo app : installed) {
            if (app.activityInfo == null || getPackageName().equals(app.activityInfo.packageName)) continue;
            CharSequence label = app.loadLabel(getPackageManager());
            if (label != null && label.toString().equalsIgnoreCase(query)) {
                launchAppFromVoice(app);
                return;
            }
            if (label != null && label.toString().toLowerCase(Locale.ROOT)
                    .contains(query.toLowerCase(Locale.ROOT))) {
                matches.add(app);
            }
        }
        if (matches.size() == 1) {
            launchAppFromVoice(matches.get(0));
        } else if (matches.size() > 1) {
            CharSequence[] labels = new CharSequence[matches.size()];
            for (int i = 0; i < matches.size(); i++) labels[i] = matches.get(i).loadLabel(getPackageManager());
            new AlertDialog.Builder(this)
                    .setTitle("Which app should I open?")
                    .setItems(labels, (dialog, which) -> launchAppFromVoice(matches.get(which)))
                    .setNegativeButton("Cancel", null)
                    .show();
        } else {
            reportDeviceInfo("I couldn't find an installed app named " + query + ".", fromVoice);
        }
    }

    private void launchAppFromVoice(ResolveInfo app) {
        Intent launch = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(app.activityInfo.packageName, app.activityInfo.name);
        launchExternal(launch, "Android couldn't open " + app.loadLabel(getPackageManager()) + ".");
    }

    private void openWebsiteFromVoice(String address, boolean fromVoice) {
        Uri uri = Uri.parse(address.contains("://") ? address : "https://" + address);
        String scheme = uri.getScheme();
        if (uri.getHost() == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            reportDeviceInfo("Say a valid website address using http or https.", fromVoice);
            return;
        }
        launchExternal(new Intent(Intent.ACTION_VIEW, uri), "No browser app is available to open this website.");
    }

    private void startTimerFromVoice(int amount, String unit) {
        int multiplier = unit.startsWith("hour") ? 3600 : unit.startsWith("minute") ? 60 : 1;
        long seconds = (long) amount * multiplier;
        if (amount < 1 || seconds > 10800) {
            showMessage("Voice timers must be between 1 second and 3 hours.");
            return;
        }
        Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, (int) seconds)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Olivia timer")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        launchExternal(intent, "No compatible clock app is available.");
    }

    private void adjustMediaVolume(boolean increase) {
        AudioManager audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audio == null || audio.isVolumeFixed()) {
            showMessage("Media volume can't be changed on this device.");
            return;
        }
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                increase ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI);
        status.setText(increase ? "Media volume increased." : "Media volume decreased.");
    }

    private void showWakeSmile() {
        if (wakeFace == null) return;
        main.removeCallbacks(hideWakeFace);
        wakeFace.setAlpha(1f);
        wakeFace.setScaleX(1f);
        wakeFace.setScaleY(1f);
        wakeFace.setVisibility(View.VISIBLE);
        wakeFace.animate().scaleX(1.15f).scaleY(1.15f).setDuration(180).withEndAction(() ->
                wakeFace.animate().scaleX(1f).scaleY(1f).setDuration(180).start()).start();
        main.postDelayed(hideWakeFace, 2200);
    }

    private void reportDeviceInfo(String message, boolean fromVoice) {
        if (status != null) status.setText(message);
        spokenResponse = message;
        if (speakButton != null) speakButton.setEnabled(true);
        if (fromVoice) speakReply(message);
    }

    private String readBatteryStatus() {
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) return "Battery status is unavailable.";
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) return "Battery status is unavailable.";
        int percent = Math.round(level * 100f / scale);
        int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return "Battery is at " + percent + " percent"
                + (plugged == 0 ? "." : " and is charging.");
    }

    private void openInternetSettings() {
        Intent intent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                : new Intent(Settings.ACTION_WIRELESS_SETTINGS);
        launchExternal(intent, "Android couldn't open internet settings.");
    }

    private void openBluetoothSettings() {
        launchExternal(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                "Android couldn't open Bluetooth settings.");
    }

    private void adjustBrightness(boolean increase, boolean fromVoice) {
        if (!Settings.System.canWrite(this)) {
            confirm("Allow brightness control",
                    "Android requires permission to change system brightness. Open the system permission screen?",
                    () -> {
                        pendingBrightnessIncrease = increase;
                        pendingBrightnessVoiceReply = fromVoice;
                        Intent intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                Uri.parse("package:" + getPackageName()));
                        try {
                            startActivityForResult(intent, REQUEST_BRIGHTNESS_SETTINGS);
                        } catch (android.content.ActivityNotFoundException ex) {
                            pendingBrightnessIncrease = null;
                            pendingBrightnessVoiceReply = false;
                            reportDeviceInfo("Android couldn't open the brightness permission screen.", fromVoice);
                        }
                    });
            return;
        }
        try {
            int current = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
            int next = Math.max(20, Math.min(255, current + (increase ? 35 : -35)));
            if (!Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, next)) {
                reportDeviceInfo("Android didn't accept the brightness change.", fromVoice);
                return;
            }
            reportDeviceInfo(increase ? "Brightness increased." : "Brightness decreased.", fromVoice);
        } catch (SecurityException ex) {
            reportDeviceInfo("Android denied permission to change brightness.", fromVoice);
        }
    }

    private void playOnlineMusic(String query) {
        String url = query == null || query.trim().isEmpty()
                ? "https://music.youtube.com/"
                : "https://music.youtube.com/search?q=" + Uri.encode(query.trim());
        launchExternal(new Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                "No browser or music app is available to play online music.");
    }

    private void goToHomeScreen() {
        launchExternal(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                "Android couldn't open the Home screen.");
    }

    private void setHandsFreeMode(boolean enabled) {
        if (wakeEnabled != enabled) {
            toggleWakeMode();
        } else if (status != null) {
            status.setText(enabled ? "Hands-free mode is already on." : "Hands-free mode is already off.");
        }
    }

    private void beginCallConfirmation(String rawNumber) {
        String number = PhoneNumberUtils.normalizeNumber(rawNumber);
        if (number == null || number.length() < 5 || number.length() > 15) {
            showMessage("Say a valid phone number, including its country code.");
            return;
        }
        if (PhoneNumberUtils.isEmergencyNumber(number)) {
            showMessage("For safety, place emergency calls directly from the phone app.");
            return;
        }
        pendingCallNumber = number;
        awaitingCallConfirmation = true;
        speakActionPrompt("I heard " + number + ". Say confirm call or override call to place it, or cancel.");
    }

    private void handleCallConfirmation(String transcript) {
        String answer = removeWakePhrase(transcript).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z ]", "").trim();
        if (answer.equals("confirm") || answer.equals("confirm call") || answer.equals("yes")
                || answer.equals("yes call") || answer.equals("call now") || answer.equals("override")
                || answer.equals("override call")) {
            awaitingCallConfirmation = false;
            requestCallPermissionAndPlaceCall();
        } else if (answer.equals("cancel") || answer.equals("no") || answer.equals("stop")) {
            cancelPendingVoiceAction("Call cancelled.");
        } else {
            speakActionPrompt("Please say confirm call or override call to place it, or cancel.");
        }
    }

    private void handleWhatsAppConfirmation(String transcript) {
        String answer = removeWakePhrase(transcript).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z ]", "").trim();
        if (answer.equals("confirm") || answer.equals("confirm draft") || answer.equals("yes")
                || answer.equals("open whatsapp") || answer.equals("override") || answer.equals("override draft")) {
            String number = pendingWhatsAppNumber;
            String message = pendingWhatsAppMessage;
            clearPendingVoiceAction();
            openWhatsAppDraft(number, message);
            status.setText("WhatsApp draft opened. Review it and tap Send when ready.");
        } else if (answer.equals("cancel") || answer.equals("no") || answer.equals("stop")) {
            cancelPendingVoiceAction("WhatsApp draft cancelled.");
        } else {
            speakActionPrompt("Please say confirm draft or override draft to open WhatsApp, or cancel.");
        }
    }

    private void requestCallPermissionAndPlaceCall() {
        if (pendingCallNumber == null) return;
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            awaitingCallPermission = true;
            main.removeCallbacks(wakeRestart);
            stopRecognition();
            requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, REQUEST_CALL);
            return;
        }
        placeCall(pendingCallNumber);
    }

    private void placeCall(String number) {
        pendingCallNumber = null;
        Intent intent = new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null));
        launchExternal(intent, "Android couldn't place this call. Check phone permission and try again.");
    }

    private boolean hasPendingVoiceAction() {
        return awaitingCallConfirmation || awaitingWhatsAppMessage || awaitingWhatsAppConfirmation;
    }

    private void clearPendingVoiceAction() {
        awaitingCallConfirmation = false;
        awaitingWhatsAppMessage = false;
        awaitingWhatsAppConfirmation = false;
        pendingActionPrompt = null;
        pendingCallNumber = null;
        pendingWhatsAppNumber = null;
        pendingWhatsAppMessage = null;
    }

    private void cancelPendingVoiceAction(String message) {
        clearPendingVoiceAction();
        if (status != null) status.setText(message);
    }

    private void speakActionPrompt(String prompt) {
        if (status != null) status.setText(prompt);
        if (speech == null) {
            cancelPendingVoiceAction("Speech output isn't available, so no action was taken.");
            return;
        }
        if (!speechReady) {
            pendingActionPrompt = prompt;
            speaking = true;
            return;
        }
        if (speech.getEngines().isEmpty()) {
            cancelPendingVoiceAction("Speech output isn't available, so no action was taken.");
            return;
        }
        speaking = true;
        int result = speech.speak(prompt, TextToSpeech.QUEUE_FLUSH, null, "olivia-action-confirmation");
        if (result == TextToSpeech.ERROR) {
            speaking = false;
            cancelPendingVoiceAction("I couldn't read the confirmation. No action was taken.");
        }
    }

    private void resumeListeningAfterSpeech() {
        if (!foreground || sending || speaking) return;
        if (hasPendingVoiceAction()) {
            main.removeCallbacks(wakeRestart);
            main.postDelayed(() -> {
                if (hasPendingVoiceAction() && foreground && !sending && !speaking) startListening();
            }, 500);
        } else {
            restartWakeListening();
        }
    }

    private void restartWakeListening() {
        if (!wakeEnabled || awaitingCallPermission || !foreground || sending || speaking) return;
        main.removeCallbacks(wakeRestart);
        main.postDelayed(wakeRestart, listening ? 700 : 800);
    }

    private void stopRecognition() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (RuntimeException ignored) {
                listening = false;
            }
        }
        listening = false;
    }

    private void updateWakeUi() {
        if (wakeButton != null) {
            wakeButton.setText(wakeEnabled ? "Hands-free: on" : "Hands-free: off");
            wakeButton.setContentDescription(wakeEnabled
                    ? "Turn off foreground hands-free listening"
                    : "Turn on foreground hands-free listening for Hey Olivia");
            wakeButton.setBackground(rounded(wakeEnabled ? Color.rgb(247, 216, 209) : Color.WHITE, dp(12)));
        }
    }

    private void sendMessage(String rawText) {
        String message = rawText.trim();
        if (message.isEmpty() || sending) return;
        if (handleLocalCommand(message, false)) {
            composer.setText("");
            return;
        }
        sending = true;
        stopRecognition();
        composer.setText("");
        InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (inputManager != null) inputManager.hideSoftInputFromWindow(composer.getWindowToken(), 0);
        addBubble("user", message);
        int pendingIndex = chat.size();
        addBubble("thinking", "Thinking…");
        sendButton.setEnabled(false);
        network.execute(() -> {
            try {
                JSONObject response = request("/api/chat", "POST", new JSONObject().put("message", message));
                String answer = response.optString("response", "").trim();
                if (answer.isEmpty()) throw new ApiException("Olivia returned an empty reply.");
                main.post(() -> {
                    replacePending(pendingIndex, "assistant", answer);
                    spokenResponse = answer;
                    if (speakButton != null) speakButton.setEnabled(true);
                    status.setText(wakeEnabled ? "Olivia replied." : "Ready to chat");
                });
            } catch (Exception ex) {
                main.post(() -> {
                    replacePending(pendingIndex, "assistant", "Error: " + displayError(ex));
                    status.setText("Message failed.");
                });
            } finally {
                main.post(() -> {
                    sending = false;
                    if (sendButton != null) sendButton.setEnabled(true);
                    restartWakeListening();
                });
            }
        });
    }

    private void speakReply(String text) {
        if (speech == null) {
            restartWakeListening();
            return;
        }
        if (!speechReady) {
            pendingSpeech = text;
            speaking = true;
            return;
        }
        if (speech.getEngines().isEmpty()) {
            restartWakeListening();
            return;
        }
        spokenResponse = text;
        speaking = true;
        int result = speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "olivia-reply");
        if (result == TextToSpeech.ERROR) {
            speaking = false;
            restartWakeListening();
        }
    }

    private void addBubble(String role, String value) {
        ChatRow row = new ChatRow(role, value);
        chat.add(row);
        TextView bubble = text(value, 16, role.equals("user") ? Color.WHITE : INK);
        bubble.setPadding(dp(14), dp(11), dp(14), dp(11));
        bubble.setBackground(rounded(role.equals("user") ? ACCENT : Color.WHITE, dp(18)));
        LinearLayout.LayoutParams params = marginParams(-2, -2, 0, dp(5), 0, dp(7));
        if (role.equals("user")) params.gravity = Gravity.END;
        messageList.addView(bubble, params);
        messageScroll.post(() -> messageScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void replacePending(int index, String role, String value) {
        if (index >= chat.size()) return;
        chat.set(index, new ChatRow(role, value));
        messageList.removeViewAt(index);
        TextView bubble = text(value, 16, role.equals("user") ? Color.WHITE : INK);
        bubble.setPadding(dp(14), dp(11), dp(14), dp(11));
        bubble.setBackground(rounded(role.equals("user") ? ACCENT : Color.WHITE, dp(18)));
        LinearLayout.LayoutParams params = marginParams(-2, -2, 0, dp(5), 0, dp(7));
        if (role.equals("user")) params.gravity = Gravity.END;
        messageList.addView(bubble, index, params);
        messageScroll.post(() -> messageScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void logout() {
        wakeEnabled = false;
        stopBackgroundWakeService();
        awaitingWakeCommand = false;
        clearPendingVoiceAction();
        pendingActionPrompt = null;
        speaking = false;
        pendingSpeech = null;
        spokenResponse = null;
        main.removeCallbacks(wakeRestart);
        stopRecognition();
        if (speech != null) speech.stop();
        if (lockButton != null) lockButton.setEnabled(false);
        network.execute(() -> {
            try {
                request("/api/logout", "POST", new JSONObject());
            } catch (Exception ignored) {
                // Clear local session even if the server session already expired.
            }
            CookieStore store = cookies.getCookieStore();
            store.removeAll();
            main.post(() -> {
                chat.clear();
                showLogin("");
            });
        });
    }

    private JSONObject request(String path, String method, JSONObject body) throws IOException, JSONException {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(baseUrl + path);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(120000);
            connection.setRequestProperty("Accept", "application/json");
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
            }
            int statusCode = connection.getResponseCode();
            InputStream stream = statusCode >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String responseText = stream == null ? "" : readAll(stream);
            JSONObject result;
            try {
                result = responseText.isEmpty() ? new JSONObject() : new JSONObject(responseText);
            } catch (JSONException ex) {
                throw new ApiException("Olivia returned an unreadable response (HTTP " + statusCode + ").");
            }
            if (statusCode < 200 || statusCode >= 300) {
                throw new ApiException(result.optString("error", "Olivia request failed (HTTP " + statusCode + ")."));
            }
            return result;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private String readAll(InputStream input) throws IOException {
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private String validateBaseUrl(String value) {
        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath())) {
                throw new IllegalArgumentException("Enter your Olivia service URL starting with https://.");
            }
            return "https://" + uri.getAuthority();
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Enter a valid HTTPS URL, for example https://your-service.onrender.com.");
        }
    }

    private String displayError(Exception error) {
        if (error instanceof ApiException) return error.getMessage();
        if (error instanceof IOException) return "Could not reach Olivia. Check the URL and your internet connection.";
        return error.getMessage() == null ? "Something went wrong." : error.getMessage();
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private Button button(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextColor(INK);
        button.setAllCaps(false);
        button.setBackground(rounded(Color.WHITE, dp(12)));
        return button;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(radius);
        return background;
    }

    private LinearLayout.LayoutParams marginParams(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(left, top, right, bottom);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class ChatRow {
        final String role;
        final String text;

        ChatRow(String role, String text) {
            this.role = role;
            this.text = text;
        }
    }

    private static final class ApiException extends IOException {
        ApiException(String message) {
            super(message);
        }
    }
}
