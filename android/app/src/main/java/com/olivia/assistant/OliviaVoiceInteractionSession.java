package com.olivia.assistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.service.voice.VoiceInteractionSession;

import java.util.UUID;

public final class OliviaVoiceInteractionSession extends VoiceInteractionSession {
    public OliviaVoiceInteractionSession(OliviaVoiceInteractionSessionService service) {
        super(service);
    }

    @Override
    public void onShow(Bundle args, int showFlags) {
        super.onShow(args, showFlags);
        String token = UUID.randomUUID().toString();
        getContext().getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(MainActivity.PREF_ASSISTANT_TOKEN, token)
                .apply();
        Intent intent = new Intent(getContext(), MainActivity.class)
                .putExtra(MainActivity.EXTRA_START_VOICE_TOKEN, token)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startAssistantActivity(intent);
        finish();
    }
}
