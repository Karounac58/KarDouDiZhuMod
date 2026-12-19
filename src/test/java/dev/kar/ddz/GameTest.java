package dev.kar.ddz;

import java.util.Arrays;
import java.util.Random;
import static dev.kar.ddz.Cards.Kind.*;
import static dev.kar.ddz.Game.Phase.*;

public final class GameTest {
    private static long cards(String ranks) {
        long bits = 0;
        for (char c : ranks.toCharArray()) {
            int r = "3456789TJQKA2xy".indexOf(c);
            long next = Long.lowestOneBit(Cards.group(r) & ~bits);
            check(r >= 0 && next != 0, ranks);
            bits |= next;
        }
        return bits;
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static Cards.Move move(String hand) { return Cards.parse(cards(hand), null); }

    private static void expect(String hand, Cards.Kind kind) {
        check(move(hand) != null && move(hand).kind() == kind, hand);
    }

    private static void rules() {
        expect("x", SINGLE);
        expect("22", PAIR);
        expect("444", TRIPLE);
        expect("777x", ONE);
        expect("88822", TWO);
        expect("TJQKA", RUN);
        expect("334455", PAIRS);
        expect("333444555", PLANE);
        expect("33344466", WINGS);
        expect("333444555678", WINGS);
        expect("3334445566", DOUBLE_WINGS);
        expect("2222xy", FOUR);
        expect("33334455", FOUR_PAIRS);
        expect("2222", BOMB);
        expect("xy", JOKERS);
        for (String bad : new String[]{"","34","3456","JQKA2","AA22xy","AAKK22",
                "333555","33344445","AAA222","33334444","334456","3334445678","33334456"})
            check(move(bad) == null, "Accepted "+bad);
        check(!move("345678").beats(move("34567")), "Run width");
        check(move("3333").beats(move("222")), "Bomb");
        check(move("xy").beats(move("2222")) && !move("2222").beats(move("xy")), "Rocket");
        check(!move("3333").beats(move("4444")), "Bomb order");
        check(Cards.parse(-1, null) == null, "Invalid mask");
    }

    private static void turns() {
        Game g = new Game(new Random(8));
        g.deal();
        for (int i=0; i<3; i++) check(g.call(g.turn,0) == null, "Pass bid");
        check(g.deals == 2 && g.phase == BID, "Redeal");
        int actor = g.turn;
        check(g.call((actor+1)%3,3) != null, "Out of turn");
        g.call(actor,2);
        check(g.call(g.turn,1) != null && g.call(g.turn,2) != null, "Bid order");
        g.call(g.turn,0);
        g.call(g.turn,0);
        check(g.landlord == actor && g.turn == actor && Long.bitCount(g.hands[actor]) == 20, "Landlord");
        check(g.play(actor,0) != null && g.play(actor,1L<<59) != null, "Invalid play");
        check(g.play(actor,g.hands[(actor+1)%3]) != null, "Stolen hand");
        g.play(actor,Long.lowestOneBit(g.hands[actor]));
        g.play(g.turn,0);
        g.play(g.turn,0);
        check(g.target == null && g.last == 0 && g.turn == actor, "Lead reset");
        g.hands[actor] = cards("4444");
        g.play(actor, cards("4444"));
        check(g.multiplier == 4 && g.scores[actor] == 16, "Bomb and spring");
        g = new Game(new Random(3));
        g.deal();
        g.call(g.turn,3);
        g.hands[g.turn] = cards("35");
        g.hands[(g.turn+1)%3] = cards("4");
        g.play(g.turn,cards("3"));
        check(g.play(g.turn, cards("4")) == null && g.spring && g.scores[g.landlord] == -12, "Counter spring");
    }

    private static void simulate() {
        Random random = new Random(104);
        for (int i=0; i<2000; i++) {
            var g = new Game(random);
            g.deal();
            check((g.kitty | g.hands[0] | g.hands[1] | g.hands[2]) == Cards.DECK, "Lost cards");
            for (long hand : g.hands) check(Long.bitCount(hand) == 17, "Deal size");
            for (int step=0; g.active() && step<180; step++) {
                int before = g.turn;
                var phase = g.phase;
                g.auto();
                check(g.turn != before || phase != g.phase, "Bot stuck "+i+" "+step);
            }
            check(g.phase == END && g.hands[g.winner] == 0, "No winner");
            check(Arrays.stream(g.scores).sum() == 0 && g.scores[g.winner] > 0, "Bad score");
        }
    }

    private static void audio() throws java.io.IOException {
        String root = "/assets/karddz/";
        var keys = Clips.catalog();
        check(keys.size()==150,"Unexpected sound catalog "+keys.size());
        try (var input = GameTest.class.getResourceAsStream(root+"sounds.json")) {
            var index = com.google.gson.JsonParser.parseReader(
                    new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            check(index.keySet().equals(keys),"Audio events and registered clips differ");
            for (String key : keys) {
                var entry = index.getAsJsonObject(key).getAsJsonArray("sounds").get(0).getAsJsonObject();
                check(entry.get("name").getAsString().equals("karddz:"+key),key);
                try (var sound = GameTest.class.getResourceAsStream(root+"sounds/"+key+".ogg")) {
                    check(sound != null && new java.io.DataInputStream(sound).readInt()==0x4f676753, "Missing Ogg "+key);
                }
            }
        }
        check(Clips.card(0,move("A")).equals("dan1") && Clips.card(1,move("2")).equals("n2"),"High cards");
        check(Clips.card(2,move("3")).equals("dan3") && Clips.card(1,move("x")).equals("n14"),"Low and joker");
        check(Clips.card(0,move("y")).equals("dan15") && Clips.card(1,move("KK")).equals("ndui13"),"Ranks");
        check(Clips.bid(1,3).voice().equals("bid_3_b") && Clips.bid(2,0).voice().equals("no_bid_male"),"Bid audio");
        check(Clips.play(0,move("3333"),true,1).effect().equals("special_bomb"),"Bomb sound");
        check(Clips.play(1,move("xy"),true,0).effect().equals("special_bomb_wangzha"),"Rocket sound");
        var plane = Clips.play(1,move("33344456"),true,2);
        check(plane.effect().equals("special_plane") && plane.voice().equals("nfeiji")
                && plane.warning().equals("nbaojing2"),"Plane and warning");
        System.out.println("Passed 150 sound resources and announcement mappings.");
    }

    public static void main(String[] args) throws java.io.IOException {
        audio();
        rules();
        turns();
        simulate();
        System.out.println("Passed rules, bidding, validation, scoring and 2,000 simulated matches.");
    }
}
