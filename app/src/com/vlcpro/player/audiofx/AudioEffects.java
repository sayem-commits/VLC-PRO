package com.vlcpro.player.audiofx;

import android.content.Context;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;

import com.vlcpro.player.Prefs;

/**
 * Wraps the platform audio effects: equalizer, loudness boost, bass boost and
 * virtualizer. Every feature degrades gracefully when unsupported by the device.
 */
public class AudioEffects {

    private final Context ctx;
    private final int session;

    private Equalizer equalizer;
    private LoudnessEnhancer enhancer;
    private BassBoost bass;
    private Virtualizer virtualizer;

    public AudioEffects(Context ctx, int audioSession) {
        this.ctx = ctx.getApplicationContext();
        this.session = audioSession;
        if (audioSession == 0) return;
        try { equalizer = new Equalizer(0, session); } catch (Throwable t) { equalizer = null; }
        try { enhancer = new LoudnessEnhancer(session); } catch (Throwable t) { enhancer = null; }
        try { bass = new BassBoost(0, session); } catch (Throwable t) { bass = null; }
        try { virtualizer = new Virtualizer(0, session); } catch (Throwable t) { virtualizer = null; }
        applyPrefs();
    }

    /** (Re)apply all effect settings from Prefs. */
    public void applyPrefs() {
        setBoost(Prefs.boostDb(ctx));
        setEqPreset(Prefs.eqPreset(ctx));
        setBass(Prefs.bassBoost(ctx));
        setVirtualizer(Prefs.virtualizer(ctx));
    }

    public void setBoost(int dB) {
        if (enhancer == null) return;
        try {
            enhancer.setEnabled(dB > 0);
            enhancer.setTargetGain(dB * 100); // mB
        } catch (Throwable ignored) {}
    }

    public void setEqPreset(int presetIndex) {
        if (equalizer == null) return;
        try {
            if (presetIndex < 0) {
                equalizer.setEnabled(false);
            } else if (presetIndex < equalizer.getNumberOfPresets()) {
                equalizer.usePreset((short) presetIndex);
                equalizer.setEnabled(true);
            }
        } catch (Throwable ignored) {}
    }

    /** Preset names for the UI; empty when the device has no equalizer. */
    public static String[] eqPresetNames(Equalizer probe) { return new String[0]; }

    public String[] presetNames() {
        if (equalizer == null) return new String[0];
        try {
            short n = equalizer.getNumberOfPresets();
            String[] out = new String[n];
            for (short i = 0; i < n; i++) out[i] = equalizer.getPresetName(i);
            return out;
        } catch (Throwable t) {
            return new String[0];
        }
    }

    public void setBass(boolean on) {
        if (bass == null) return;
        try {
            bass.setEnabled(on);
            if (on && bass.getStrengthSupported()) bass.setStrength((short) 800);
        } catch (Throwable ignored) {}
    }

    public void setVirtualizer(boolean on) {
        if (virtualizer == null) return;
        try {
            boolean supported = virtualizer.getStrengthSupported();
            virtualizer.setEnabled(on && supported);
            if (on && supported) virtualizer.setStrength((short) 600);
        } catch (Throwable ignored) {}
    }

    public boolean hasEqualizer() { return equalizer != null; }
    public boolean hasBass() { return bass != null; }
    public boolean hasVirtualizer() { return virtualizer != null; }
    public boolean hasBoost() { return enhancer != null; }

    public void release() {
        try { if (equalizer != null) equalizer.release(); } catch (Throwable ignored) {}
        try { if (enhancer != null) enhancer.release(); } catch (Throwable ignored) {}
        try { if (bass != null) bass.release(); } catch (Throwable ignored) {}
        try { if (virtualizer != null) virtualizer.release(); } catch (Throwable ignored) {}
        equalizer = null; enhancer = null; bass = null; virtualizer = null;
    }

    public static final String[] BOOST_LABELS = {
            "Off", "+3 dB", "+6 dB", "+9 dB", "+12 dB", "+15 dB"
    };
}
