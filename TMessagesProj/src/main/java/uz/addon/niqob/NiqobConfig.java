package uz.addon.niqob;

/**
 * The entry code's salted hash. Empty for now: no code, a tap on the converter's
 * result opens Telegram. The build writes it from the UNLOCK_CODE secret when that
 * secret exists (Tools/addon/gen_niqob.py).
 */
final class NiqobConfig {

    private NiqobConfig() {
    }

    static final String SALT = "";
    static final String HASH = "";
    static final int ITERATIONS = 0;
}
