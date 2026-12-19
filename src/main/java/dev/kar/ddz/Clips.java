package dev.kar.ddz;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;

/** Choose a single variation on the server so everyone at the table hears the same line. */
final class Clips {
    record Cue(String voice, String warning, String effect, boolean chat) {
        static Cue line(String voice) { return new Cue(voice, null, null, false); }
    }

    static final Map<String,String> CHAT = Map.of(
            "coffee", "给阿姨倒一杯卡布奇诺！", "seventeen", "17 张牌你能秒我？",
            "bombshow", "开始你的炸弹秀！", "dede", "得得得得得得～",
            "grab", "抢地主", "no_grab", "不抢", "double", "加倍",
            "no_double", "不加倍", "super_double", "超级加倍");
    private static final List<String> PASS = List.of("pass_no","pass_cannot","pass_skip_a","pass_skip_b");
    private static final List<String> BEAT = List.of("beat_higher","beat_cover","beat_crush");

    private static String actor(int seat, String line) {
        return line + (seat == 1 ? "_female" : "_male");
    }

    static Cue chat(int seat, String key) {
        if (!CHAT.containsKey(key)) throw new IllegalArgumentException(key);
        String voice = switch (key) {
            case "coffee", "seventeen", "bombshow", "dede" -> "chat_" + key;
            default -> actor(seat, key);
        };
        return new Cue(voice, null, null, true);
    }

    static Cue bid(int seat, int value) {
        return Cue.line(value == 0 ? actor(seat,"no_bid") : "bid_" + value + (seat == 1 ? "_b" : "_a"));
    }

    static Cue pass(int seat) {
        return Cue.line(passLine(seat, ThreadLocalRandom.current().nextInt(PASS.size()+1)));
    }

    private static String passLine(int seat, int index) {
        if (index == PASS.size()) return seat == 1 ? "nbuyao1" : "buyao1";
        return actor(seat, PASS.get(index));
    }

    static String card(int seat, Cards.Move move) {
        // The recordings number A and 2 first. Internal ranks begin with 3.
        int rank = move.top() >= 13 ? move.top()+1 : (move.top()+2)%13+1;
        String prefix = seat == 1 ? "n" : "";
        return prefix + switch (move.kind()) {
            case SINGLE -> (seat == 1 ? "" : "dan") + rank;
            case PAIR -> "dui" + rank;
            case TRIPLE -> "tuple" + rank;
            case ONE -> "sandaiyi";
            case TWO -> "sandaiyidui";
            case RUN -> "shunzi";
            case PAIRS -> "liandui";
            case PLANE, WINGS, DOUBLE_WINGS -> "feiji";
            case FOUR -> "sidaier";
            case FOUR_PAIRS -> "sidailiangdui";
            case BOMB -> "zhadan";
            case JOKERS -> "wangzha";
        };
    }

    static Cue play(int seat, Cards.Move move, boolean answering, int left) {
        String effect = switch (move.kind()) {
            case PLANE, WINGS, DOUBLE_WINGS -> "special_plane";
            case BOMB -> "special_bomb";
            case JOKERS -> "special_bomb_wangzha";
            default -> null;
        };
        String line = card(seat, move);
        if (answering && effect == null && left != 0) {
            int variation = ThreadLocalRandom.current().nextInt(12);
            if (variation < BEAT.size()) line = actor(seat,BEAT.get(variation));
        }
        String warn = left == 1 || left == 2 ? (seat == 1 ? "nbaojing" : "baojing") + left : null;
        return new Cue(line, warn, effect, false);
    }

    static Set<String> catalog() {
        var names = new TreeSet<>(List.of("welcome","bgm","exciting","win","lose"));
        for (int seat=0; seat<=1; seat++) {
            for (String key : CHAT.keySet()) names.add(chat(seat,key).voice());
            for (String key : BEAT) names.add(actor(seat,key));
            for (int i=0; i<=3; i++) names.add(bid(seat,i).voice());
            for (int i=0; i<=PASS.size(); i++) names.add(passLine(seat,i));
            for (var kind : Cards.Kind.values()) {
                for (int top=0; top<kind.limit(); top++) {
                    var cue = play(seat, new Cards.Move(kind,top,kind.width()),false,1+top%2);
                    names.add(cue.voice());
                    names.add(cue.warning());
                    if (cue.effect()!=null) names.add(cue.effect());
                }
            }
        }
        return names;
    }
}
