package dev.kar.ddz;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;

import static dev.kar.ddz.Game.Phase.*;

/** One audio session per local player. Keep handles so leaving never stops another mod's sounds. */
final class TableAudio {
    private int room = -1;
    private Game.Phase phase;
    private SoundInstance music, speech, effect;
    private String track, warning, result;
    private Clips.Cue deferred;
    private boolean reporting;
    private int retry, chatTicks;
    private String queuedChat;

    private static SoundManager manager() {
        return Minecraft.getInstance().getSoundManager();
    }

    private static SoundInstance play(String name, SoundSource category, float volume) {
        var sound = new SimpleSoundInstance(ResourceLocation.fromNamespaceAndPath("karddz", name),
                category, volume, 1, SoundInstance.createUnseededRandom(), category == SoundSource.MUSIC,
                0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        manager().play(sound);
        return sound;
    }

    private static void stop(SoundInstance sound) {
        if (sound != null) manager().stop(sound);
    }

    void leave() {
        if (room < 0) return;
        stop(music);
        stop(speech);
        stop(effect);
        music = speech = effect = null;
        track = warning = result = queuedChat = null;
        reporting = false;
        deferred = null;
        phase = null;
        room = -1;
    }

    void receive(Network.State s) {
        if (s.self() < 0 || s.host() < 0) {
            if (room == s.room()) leave();
            return;
        }
        if (room != s.room() || phase == END && s.phase() != END) leave();
        room = s.room();
        boolean finished = phase != END && s.phase() == END;
        phase = s.phase();
        if (phase != END) {
            boolean tense = false;
            for (var seat : s.seats()) if (seat.count() == 1 || seat.count() == 2) tense = true;
            music(phase == WAIT ? "welcome" : tense ? "exciting" : "bgm");
        }

        var cue = s.sound();
        if (cue != null && cue.chat()) {
            queuedChat = cue.voice();
            chatTicks = 70;
        } else if (cue != null) {
            if (!finished && reporting && cue.effect() == null) deferred = cue;
            else announce(cue);
        }
        if (finished) {
            music(null);
            warning = queuedChat = null;
            deferred = null;
            result = s.seats()[s.self()].score() > 0 ? "win" : "lose";
        }
    }

    private void music(String name) {
        if (java.util.Objects.equals(name, track)) return;
        stop(music);
        track = name;
        music = name == null ? null : play(name, SoundSource.MUSIC, .32f);
        retry = 40;
    }

    private void speak(String line, boolean alert, boolean chat) {
        stop(speech);
        reporting = alert;
        speech = play(line, SoundSource.VOICE, chat ? .72f : .95f);
    }

    private void announce(Clips.Cue cue) {
        deferred = null;
        warning = cue.warning();
        speak(cue.voice(),false,false);
        if (cue.effect() != null) {
            stop(effect);
            effect = play(cue.effect(),SoundSource.PLAYERS,.85f);
        }
    }

    void tick() {
        if (room < 0) return;
        if (music != null && --retry <= 0) {
            // Resource reloads and changes to the music slider may stop a looping stream.
            if (!manager().isActive(music)) music = play(track, SoundSource.MUSIC, .32f);
            retry = 40;
        }
        if (effect != null && !manager().isActive(effect)) effect = null;
        if (queuedChat != null && --chatTicks <= 0) queuedChat = null;
        if (speech != null && manager().isActive(speech)) return;
        speech = null;
        reporting = false;
        if (deferred != null) {
            announce(deferred);
        } else if (warning != null) {
            speak(warning,true,false);
            warning = null;
        } else if (effect == null) {
            if (result != null) {
                effect = play(result, SoundSource.PLAYERS,.85f);
                result = null;
            } else {
                if (phase == END) music("welcome");
                if (queuedChat != null) {
                    speak(queuedChat,false,true);
                    queuedChat = null;
                }
            }
        }
    }
}
