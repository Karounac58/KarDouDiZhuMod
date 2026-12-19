package dev.kar.ddz;

import java.util.Arrays;
import java.util.Collections;
import java.util.Random;
import java.util.stream.IntStream;

final class Game {
    enum Phase { WAIT, BID, PLAY, END }
    final long[] hands = new long[3];
    final int[] plays = new int[3];
    final int[] scores = new int[3];
    final String[] actions = new String[3];
    final Random random;
    Phase phase = Phase.WAIT;
    int turn = -1, landlord = -1, leader = -1, bid, calls, multiplier = 1, winner = -1;
    long kitty, last;
    Cards.Move target;
    boolean spring;
    int deals;
    Clips.Cue pendingSound;

    Game(Random random) {
        this.random = random;
        Arrays.fill(actions, "");
    }

    void deal() {
        var deck = new java.util.ArrayList<>(IntStream.range(0, 54).boxed().toList());
        Collections.shuffle(deck, random);
        Arrays.fill(actions, "");
        Arrays.fill(hands, 0);
        for (int i = 0; i < 51; i++) hands[i % 3] |= 1L << deck.get(i);
        kitty = Cards.DECK ^ (hands[0] | hands[1] | hands[2]);
        phase = Phase.BID;
        deals++;
        turn = random.nextInt(3);
        calls = bid = 0;
        landlord = -1;
    }

    boolean active() { return phase == Phase.PLAY || phase == Phase.BID; }

    String call(int actor, int value) {
        if (phase != Phase.BID || actor != turn) return "还没轮到你叫分";
        if (value < 0 || value > 3 || value != 0 && value <= bid) return "请叫更高的分数或不叫";
        pendingSound = Clips.bid(actor,value);
        if (value != 0) {
            landlord = actor;
            bid = value;
        }
        actions[actor] = value == 0 ? "不叫" : value + " 分";
        calls++;
        turn = (turn + 1) % 3;
        if (calls == 3 && bid == 0) {
            deal();
        } else if (calls == 3 || bid == 3) {
            phase = Phase.PLAY;
            turn = landlord;
            hands[landlord] |= kitty;
            Arrays.fill(actions, "");
            actions[turn] = "地主先出";
        }
        return null;
    }

    String play(int actor, long cards) {
        if (phase != Phase.PLAY || actor != turn) return "还没轮到你出牌";
        if (cards == 0) {
            if (target == null) return "首出不能过牌";
            pendingSound = Clips.pass(actor);
            actions[actor] = "不要";
        } else {
            if ((hands[actor] & cards) != cards) return "只能出自己的牌";
            var move = Cards.parse(cards, target);
            if (move == null) return "所选牌型不成立";
            if (!move.beats(target)) return "请出更大的同型牌或炸弹";
            if (move.bomb()) multiplier *= 2;
            hands[actor] ^= cards;
            pendingSound = Clips.play(actor,move,target != null,Long.bitCount(hands[actor]));
            plays[actor]++;
            target = move;
            last = cards;
            leader = actor;
            actions[actor] = move.kind().label;
            if (hands[actor] == 0) {
                finish(actor);
                return null;
            }
        }
        turn = (turn + 1) % 3;
        actions[turn] = "";
        if (turn == leader) {
            target = null;
            last = 0;
        }
        return null;
    }

    private void finish(int actor) {
        phase = Phase.END;
        winner = actor;
        turn = -1;
        spring = actor == landlord
                ? plays[(actor + 1) % 3] == 0 && plays[(actor + 2) % 3] == 0
                : plays[landlord] == 1;
        if (spring) multiplier *= 2;
        int unit = bid * multiplier * (actor == landlord ? 1 : -1);
        for (int i = 0; i < 3; i++) scores[i] = i == landlord ? 2 * unit : -unit;
    }

    void auto() {
        if (phase == Phase.BID) {
            int strength = Long.bitCount(hands[turn] >>> 48);
            int value = Math.min(3, Math.max(1, strength - 1));
            call(turn, value > bid ? value : 0);
        } else if (phase == Phase.PLAY) {
            long pick = Cards.suggest(hands[turn], target);
            if (target != null && leader != landlord && turn != landlord && pick != hands[turn]) pick = 0;
            play(turn, pick);
        }
    }
}
