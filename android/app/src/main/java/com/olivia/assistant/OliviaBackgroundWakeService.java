package com.olivia.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public final class OliviaBackgroundWakeService extends Service {
    static final String ACTION_START = "com.olivia.assistant.action.START_BACKGROUND_WAKE";
    static final String ACTION_STOP = "com.olivia.assistant.action.STOP_BACKGROUND_WAKE";
    static final String CHANNEL_ID = "olivia_background_wake";
    private static final int NOTIFICATION_ID = 712;
    private static final int MAX_RETRIES = 5;
    private static final Pattern WAKE_PHRASE = Pattern.compile("(?i)^\\s*(?:hey\\s+)?olivia\\b");

    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private boolean listening;
    private boolean waitingForUser;
    private int retryCount;
    private final Runnable restartListening = this::startRecognition;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                .putBoolean(MainActivity.PREF_BACKGROUND_WAKE_ENABLED, true)
                .apply();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent == null || !ACTION_START.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, buildNotification(false),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIFICATION_ID, buildNotification(false));
            }
        } catch (IllegalArgumentException | SecurityException ex) {
            getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(MainActivity.PREF_BACKGROUND_WAKE_ENABLED, false)
                    .putString(MainActivity.PREF_BACKGROUND_WAKE_ERROR,
                            "Android couldn't start background microphone listening. Check Olivia's permissions and app battery settings.")
                    .apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            waitingForUser = true;
            updateNotification(false, "Speech recognition is unavailable. Tap to open Olivia.");
            return START_NOT_STICKY;
        }
        startRecognition();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(restartListening);
        if (recognizer != null) {
            recognizer.cancel();
            recognizer.destroy();
            recognizer = null;
        }
        listening = false;
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                .putBoolean(MainActivity.PREF_BACKGROUND_WAKE_ENABLED, false)
                .apply();
        super.onDestroy();
    }

    private void startRecognition() {
        if (waitingForUser || listening) return;
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {
                    listening = true;
                    updateNotification(false, "Listening for “Hey Olivia”.");
                }

                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }
                @Override public void onEndOfSpeech() { listening = false; }

                @Override public void onError(int error) {
                    listening = false;
                    retryListening();
                }

                @Override public void onResults(Bundle results) {
                    listening = false;
                    ArrayList<String> matches = results.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (matches != null && !matches.isEmpty()
                            && WAKE_PHRASE.matcher(matches.get(0)).find()) {
                        waitingForUser = true;
                        updateNotification(true, "Olivia heard you. Tap to open and continue.");
                        return;
                    }
                    retryCount = 0;
                    main.postDelayed(restartListening, 700);
                }

                @Override public void onPartialResults(Bundle partialResults) { }
                @Override public void onEvent(int eventType, Bundle params) { }
            });
        }

        Intent request = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        request.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        request.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
        request.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        request.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        try {
            recognizer.startListening(request);
        } catch (IllegalStateException ex) {
            listening = false;
            retryListening();
        }
    }

    private void retryListening() {
        if (waitingForUser) return;
        retryCount++;
        if (retryCount >= MAX_RETRIES) {
            waitingForUser = true;
            updateNotification(false, "Listening paused after repeated errors. Tap to open Olivia.");
            return;
        }
        updateNotification(false, "Listening paused; retrying.");
        main.removeCallbacks(restartListening);
        main.postDelayed(restartListening, 1200L * retryCount);
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Olivia background listening",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Shows when Olivia is listening for the wake phrase.");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    private void updateNotification(boolean wakeDetected, String message) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(wakeDetected, message));
    }

    private Notification buildNotification(boolean wakeDetected) {
        return buildNotification(wakeDetected,
                wakeDetected ? "Olivia heard you. Tap to open and continue." : "Listening for “Hey Olivia”.");
    }

    private Notification buildNotification(boolean wakeDetected, String message) {
        String token = UUID.randomUUID().toString();
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                .putString(MainActivity.PREF_ASSISTANT_TOKEN, token)
                .apply();
        Intent openOlivia = new Intent(this, MainActivity.class)
                .putExtra(MainActivity.EXTRA_START_VOICE_TOKEN, token)
                .putExtra(MainActivity.EXTRA_WAKE_DETECTED, wakeDetected)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPendingIntent = PendingIntent.getActivity(this, 712,
                openOlivia, pendingIntentFlags());

        Intent stopService = new Intent(this, OliviaBackgroundWakeService.class)
                .setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(this, 713,
                stopService, pendingIntentFlags());

        Notification.Builder notification = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return notification
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Olivia")
                .setContentText(message)
                .setContentIntent(openPendingIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, "Stop listening", stopPendingIntent)
                .build();
    }

    private int pendingIntentFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    }
}
