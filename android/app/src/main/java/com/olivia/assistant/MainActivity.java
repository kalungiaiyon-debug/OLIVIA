package com.olivia.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String PREFS = "olivia_settings";
    private static final String PREF_URL = "service_url";
    private static final int REQUEST_AUDIO = 41;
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
    private Button lockButton;
    private SpeechRecognizer recognizer;
    private TextToSpeech speech;
    private String baseUrl = "";
    private String pendingSpeech;
    private String spokenResponse;
    private boolean foreground;
    private boolean wakeEnabled;
    private boolean awaitingWakeCommand;
    private boolean listening;
    private boolean sending;
    private boolean speaking;
    private boolean speechReady;
    private final Runnable wakeRestart = () -> {
        if (wakeEnabled && foreground && !sending && !speaking) startListening();
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(39, 52, 44));
        getWindow().setNavigationBarColor(Color.rgb(39, 52, 44));
        cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        java.net.CookieHandler.setDefault(cookies);
        preferences = getSharedPreferences(PREFS, MODE_PRIVATE);
        baseUrl = preferences.getString(PREF_URL, "");
        speech = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                speechReady = true;
                speech.setLanguage(Locale.getDefault());
                if (pendingSpeech != null) {
                    String text = pendingSpeech;
                    pendingSpeech = null;
                    speakReply(text);
                }
            } else {
                speaking = false;
                restartWakeListening();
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
                    restartWakeListening();
                });
            }

            @Override
            public void onError(String utteranceId) {
                main.post(() -> {
                    speaking = false;
                    restartWakeListening();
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
        if (wakeEnabled) restartWakeListening();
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
        lockButton = button("Lock");
        header.addView(lockButton);
        lockButton.setOnClickListener(view -> logout());
        root.addView(header, marginParams(-1, -2, 0, 0, 0, dp(10)));

        status = text("Ready to chat", 13, MUTED);
        root.addView(status, marginParams(-1, -2, 0, 0, 0, dp(8)));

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
    }

    private void toggleWakeMode() {
        if (wakeEnabled) {
            wakeEnabled = false;
            awaitingWakeCommand = false;
            main.removeCallbacks(wakeRestart);
            stopRecognition();
            status.setText("Wake phrase off.");
            updateWakeUi();
            return;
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

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_AUDIO) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startListening();
        } else {
            wakeEnabled = false;
            status.setText("Microphone permission is needed for voice input.");
            updateWakeUi();
        }
    }

    private void startListening() {
        if (!foreground || sending || speaking) return;
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {
                    listening = true;
                    status.setText(wakeEnabled
                            ? (awaitingWakeCommand ? "Olivia heard you. Ask your question now." : "Listening for “Hey Olivia”…")
                            : "Listening…");
                }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }
                @Override public void onEndOfSpeech() { listening = false; }
                @Override public void onError(int error) {
                    listening = false;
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
                        restartWakeListening();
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
        if (!wakeEnabled) {
            composer.setText(transcript);
            sendMessage(transcript);
            return;
        }
        String spoken = transcript.trim();
        if (awaitingWakeCommand) {
            awaitingWakeCommand = false;
            spoken = spoken.replaceFirst("(?i)^\\s*(?:hey\\s+)?olivia[\\s,.:;!?-]*", "").trim();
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
        composer.setText(spoken);
        sendMessage(spoken);
    }

    private void restartWakeListening() {
        if (!wakeEnabled || !foreground || sending || speaking) return;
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
            wakeButton.setText(wakeEnabled ? "Listening for “Hey Olivia”…" : "Enable “Hey Olivia”");
            wakeButton.setBackground(rounded(wakeEnabled ? Color.rgb(247, 216, 209) : Color.WHITE, dp(12)));
        }
    }

    private void sendMessage(String rawText) {
        String message = rawText.trim();
        if (message.isEmpty() || sending) return;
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
                    speakReply(answer);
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
        awaitingWakeCommand = false;
        speaking = false;
        pendingSpeech = null;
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
