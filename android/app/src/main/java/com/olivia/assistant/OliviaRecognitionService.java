package com.olivia.assistant;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

public final class OliviaRecognitionService extends RecognitionService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private Callback activeCallback;
    private SpeechRecognizer recognizer;

    @Override
    protected void onStartListening(Intent recognizerIntent, Callback callback) {
        main.post(() -> startListeningOnMain(recognizerIntent, callback));
    }

    @Override
    protected void onStopListening(Callback callback) {
        main.post(() -> {
            if (callback == activeCallback && recognizer != null) recognizer.stopListening();
        });
    }

    @Override
    protected void onCancel(Callback callback) {
        main.post(() -> {
            if (callback == activeCallback) releaseRecognizer();
        });
    }

    private void startListeningOnMain(Intent intent, Callback callback) {
        releaseRecognizer();
        activeCallback = callback;
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle params) {
                    forward(callback, target -> target.readyForSpeech(params));
                }

                @Override
                public void onBeginningOfSpeech() {
                    forward(callback, Callback::beginningOfSpeech);
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                    forward(callback, target -> target.rmsChanged(rmsdB));
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                    forward(callback, target -> target.bufferReceived(buffer));
                }

                @Override
                public void onEndOfSpeech() {
                    forward(callback, Callback::endOfSpeech);
                }

                @Override
                public void onError(int error) {
                    forward(callback, target -> target.error(error));
                    finish(callback);
                }

                @Override
                public void onResults(Bundle results) {
                    forward(callback, target -> target.results(results));
                    finish(callback);
                }

                @Override
                public void onPartialResults(Bundle results) {
                    forward(callback, target -> target.partialResults(results));
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
            });
            recognizer.startListening(intent);
        } catch (RuntimeException ex) {
            forward(callback, target -> target.error(SpeechRecognizer.ERROR_CLIENT));
            finish(callback);
        }
    }

    private void forward(Callback callback, CallbackAction action) {
        if (callback != activeCallback) return;
        try {
            action.run(callback);
        } catch (RemoteException ex) {
            finish(callback);
        }
    }

    private void finish(Callback callback) {
        main.post(() -> {
            if (callback == activeCallback) releaseRecognizer();
        });
    }

    private void releaseRecognizer() {
        activeCallback = null;
        if (recognizer != null) {
            SpeechRecognizer oldRecognizer = recognizer;
            recognizer = null;
            oldRecognizer.cancel();
            oldRecognizer.destroy();
        }
    }

    private interface CallbackAction {
        void run(Callback callback) throws RemoteException;
    }
}