package uz.addon.tarjimon;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The same text rules as translate.py on the server:
 * - needsTranslation(): is a received message Uzbek already? (Uzbek ones are never sent to the AI);
 * - toCyrillic(): Uzbek Latin -> Cyrillic, letter by letter (when the AI fails);
 * - matchPunct(): no punctuation in what the owner wrote -> none in the translation either.
 */
public final class UzText {

    private UzText() {
    }

    private static final Pattern NOISE = Pattern.compile("https?://\\S+|www\\.\\S+|\\S+@\\S+\\.\\S+|[@#/][\\p{L}\\p{N}_]+|\\d+"); // Android has no UNICODE_CHARACTER_CLASS
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}]+(?:['ʻʼ‘’`][\\p{L}\\p{M}]+)*");
    private static final String UZ_CYR_LETTERS = "ўқғҳЎҚҒҲ";
    private static final Set<String> UZ_LAT = set(
            "va bu shu u men sen siz biz ular nima nega qanday qachon qayer qayerda qayerga qani kim qancha nechta " +
            "ha yoq yo'q bor emas kerak mumkin edi ekan ekanku endi hozir keyin oldin bugun ertaga kecha hali allaqachon " +
            "uchun bilan ham lekin ammo yoki agar chunki shuning juda ko'p kop oz bir ikki uch yana faqat hamma " +
            "salom assalomu assalom aleykum alaykum vaaleykum rahmat raxmat katta kichik yaxshi yomon zo'r zor mayli " +
            "xop xo'p bo'ldi boldi bo'lsa bolsa bo'lib bolib qil qiling qilib qildim qilaman qilasan qilyapman qilyapsan " +
            "qilmoq qilish ber bering berib berdim beraman ol oling olib oldim olaman kel keling kelib keldim kelaman " +
            "ket keting ketdim ketaman bor boring bordim boraman yoz yozing yozdim yozaman de dedim dedi deding " +
            "aka akajon akam aka opa opajon opam uka ukam singlim singil ona onam ota otam do'stim dostim jigar jigarim " +
            "xola amaki tog'a toga bola bolalar uy uyda ish ishda ishlar pul narsa gap gaplar vaqt vaqtim kun yil " +
            "qalesan qalaysan qalaysiz qalesiz yaxshimisiz yaxshimisan tinchmi tinchmisan tinchlik nimagap nima gap " +
            "iltimos kechirasiz uzr mashaalloh mashallah inshaalloh inshallah alhamdulillah xudo xudoga olloh " +
            "ketyapman kelyapman boryapman yozyapman qilyapti kelyapti ketyapti borman yoqman bilaman bilmayman");
    private static final Pattern UZ_SUFFIX = Pattern.compile("(?:lar|larni|larga|larda|lardan|ning|dagi|ganman|yapman|yapsan|yapti|" +
            "moqda|miz|siz|sizmi|mi|mas|maymi|dim|ding|dik|ingiz|imiz|ingni|ishga|" +
            "ishni|dan|ga|da|ni|man|san)$");
    private static final Set<String> EN = set(
            "the a an and or but is are was were be been to of in on at for with from this that these those it its " +
            "i you he she we they me him her us them my your his our their what why how when where who which " +
            "yes no not do does did have has had will would can could should hi hello thanks thank please ok okay " +
            "good bad great love like know think want need see go come get make just very really so if then there");
    private static final Set<String> RU = set(
            "и в не на я что ты это как а да нет так все всё он она мы вы они по но с у же бы ну тебя меня тебе мне " +
            "есть был была было привет спасибо хорошо ладно давай где когда почему кто чем там тут уже еще ещё " +
            "очень просто только можно нужно надо будет или если вот его ее её их мой твой наш ваш брат сестра");
    private static final Set<String> UZ_CYR = set(
            "салом ассалому алейкум раҳмат рахмат яхши нима нега қандай қачон ҳа йўқ бор эмас керак мумкин " +
            "учун билан ҳам лекин ака опа ука мен сен сиз биз улар бугун эртага ҳозир кейин ишлар қалесан");

    private static Set<String> set(String words) {
        return new HashSet<>(Arrays.asList(words.split("\\s+")));
    }

    private static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = WORD.matcher(NOISE.matcher(text).replaceAll(" "));
        while (m.find()) out.add(m.group().toLowerCase(Locale.ROOT));
        return out;
    }

    /** TRUE: translate, FALSE: leave it (Uzbek, or nothing to translate), null: not sure (the AI decides). */
    private static final Pattern CYR2 = Pattern.compile("[\u0400-\u04ff]{2}");
    private static final Pattern CYR = Pattern.compile("[\u0400-\u04ff]");
    private static final Pattern UZ_CYR_ONLY = Pattern.compile("[ўқғҳЎҚҒҲ]");

    /** Plainly Russian (the web app's test): Cyrillic, with none of the Uzbek-only letters. */
    public static boolean plainRussian(String text) {
        return text != null && CYR2.matcher(text).find() && !UZ_CYR_ONLY.matcher(text).find();
    }

    public static boolean hasCyrillic(String text) {
        return text != null && CYR.matcher(text).find();
    }

    public static Boolean needsTranslation(String text) {
        List<String> ws = words(text);
        int letters = 0;
        for (String w : ws) letters += w.length();
        if (letters < 2) return false;
        int cyr = 0, lat = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= 'Ѐ' && ch <= 'ӿ') cyr++;
            else if (ch < 128 && Character.isLetter(ch)) lat++;
        }
        if (cyr > lat) {
            for (int i = 0; i < text.length(); i++) {
                if (UZ_CYR_LETTERS.indexOf(text.charAt(i)) >= 0) return false;
            }
            int uz = 0, ru = 0;
            for (String w : ws) {
                if (UZ_CYR.contains(w)) uz++;
                if (RU.contains(w)) ru++;
            }
            if (uz > 0 && uz >= ru) return false;
            return (ru > 0 || ws.size() > 2) ? Boolean.TRUE : null;
        }
        if (lat == 0) return true;
        int strong = 0, weak = 0, en = 0;
        for (String w : ws) {
            String n = w.replace('ʻ', '\'').replace('ʼ', '\'').replace('‘', '\'').replace('’', '\'').replace('`', '\'');
            if (UZ_LAT.contains(n) || ((n.contains("o'") || n.contains("g'")) && !EN.contains(n))) strong++;
            if (n.length() > 4 && !EN.contains(n) && !UZ_LAT.contains(n) && UZ_SUFFIX.matcher(n).find()) weak++;
            if (EN.contains(n)) en++;
        }
        if (strong > 0 && strong + weak >= en) return false;
        if (weak >= 2 && en == 0) return false;
        if (en > strong + weak) return true;
        return null;
    }

    // --- Uzbek Latin -> Cyrillic -------------------------------------------------------
    private static final String APOS = "'ʻʼ‘’`";
    private static final Map<Character, String> SIMPLE = new HashMap<>();

    static {
        String lat = "abdefghijklmnopqrstuvxyz", cyr = "абдэфгҳижклмнопқрстувхйз";
        for (int i = 0; i < lat.length(); i++) SIMPLE.put(lat.charAt(i), String.valueOf(cyr.charAt(i)));
        SIMPLE.put('c', "с");
        SIMPLE.put('w', "в");
    }

    public static String toCyrillic(String text) {
        StringBuilder out = new StringBuilder();
        int i = 0, n = text.length();
        while (i < n) {
            char ch = text.charAt(i);
            char lo = Character.toLowerCase(ch);
            char nxt = i + 1 < n ? Character.toLowerCase(text.charAt(i + 1)) : 0;
            char after = i + 2 < n ? text.charAt(i + 2) : 0;
            boolean start = i == 0 || !Character.isLetter(text.charAt(i - 1));
            boolean up = Character.isUpperCase(ch);
            boolean whole = up && i + 1 < n && Character.isUpperCase(text.charAt(i + 1));
            String s;
            int used;
            if ((lo == 'o' || lo == 'g') && nxt != 0 && APOS.indexOf(nxt) >= 0) {
                s = lo == 'o' ? "ў" : "ғ";
                used = 2;
            } else if (lo == 's' && nxt == 'h') {
                s = "ш";
                used = 2;
            } else if (lo == 'c' && nxt == 'h') {
                s = "ч";
                used = 2;
            } else if (lo == 'y' && nxt != 0 && "oaue".indexOf(nxt) >= 0 && !(after != 0 && APOS.indexOf(after) >= 0)) {
                s = nxt == 'o' ? "ё" : nxt == 'a' ? "я" : nxt == 'u' ? "ю" : "е";
                used = 2;
            } else if (lo == 'e') {
                s = start ? "э" : "е";
                used = 1;
            } else if (APOS.indexOf(ch) >= 0 && i > 0 && Character.isLetter(text.charAt(i - 1)) && i + 1 < n && Character.isLetter(text.charAt(i + 1))) {
                s = "ъ";
                used = 1;
            } else if (SIMPLE.containsKey(lo)) {
                s = SIMPLE.get(lo);
                used = 1;
            } else {
                out.append(ch);
                i++;
                continue;
            }
            out.append(whole ? s.toUpperCase(Locale.ROOT) : up ? s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1) : s);
            i += used;
        }
        return out.toString();
    }

    // --- punctuation follows the owner's own message ---------------------------------------
    private static final String PUNCT = ".,!?;:…";
    private static final Pattern KEEP = Pattern.compile("(?:https?://|www\\.)\\S*[^\\s.,!?;:…»)\"]|\\S+@\\S+\\.\\w+|\\d+(?:[.,:]\\d+)+");

    public static boolean hasPunct(String text) {
        String t = KEEP.matcher(text).replaceAll(" ");
        for (int i = 0; i < t.length(); i++) if (PUNCT.indexOf(t.charAt(i)) >= 0) return true;
        return false;
    }

    private static String unpunct(String part) {
        part = part.replaceAll("(?<=\\w)\\s+[—–-]+\\s+(?=\\w)", " ");
        part = part.replaceAll("[.,!?;:…«»\"„“”—–]+", " ");
        part = part.replaceAll("[ \\t]{2,}", " ");
        return part.replaceAll(" *\\n *", "\n");
    }

    public static String stripPunct(String text) {
        StringBuilder out = new StringBuilder();
        Matcher m = KEEP.matcher(text);
        int pos = 0;
        while (m.find()) {
            out.append(unpunct(text.substring(pos, m.start())));
            out.append(m.group());
            pos = m.end();
        }
        out.append(unpunct(text.substring(pos)));
        return out.toString().trim();
    }

    public static String matchPunct(String src, String out) {
        return hasPunct(src) ? out : stripPunct(out);
    }
}
