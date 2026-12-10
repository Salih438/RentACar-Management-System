import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Parola {
    private static final int TUR_SAYISI = 600_000;
    private static final int TUZ_BOYUTU = 16;
    private static final int OZET_BIT = 256;
    private static final String ALGORITMA = "PBKDF2WithHmacSHA256";
    private static final SecureRandom RASTGELE = new SecureRandom();

    private Parola() {}

    static String ozetle(char[] parola) {
        byte[] tuz = new byte[TUZ_BOYUTU];
        RASTGELE.nextBytes(tuz);
        Base64.Encoder base64 = Base64.getEncoder();
        return base64.encodeToString(tuz) + "$" + base64.encodeToString(turet(parola, tuz));
    }

    static boolean dogrula(char[] parola, String kayit) {
        if (kayit == null) {
            return false;
        }
        String[] parcalar = kayit.split("\\$", -1);
        if (parcalar.length != 2) {
            return false;
        }
        try {
            Base64.Decoder base64 = Base64.getDecoder();
            byte[] tuz = base64.decode(parcalar[0]);
            byte[] ozet = base64.decode(parcalar[1]);
            return tuz.length == TUZ_BOYUTU && ozet.length == OZET_BIT / 8
                    && MessageDigest.isEqual(ozet, turet(parola, tuz));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static boolean yeniParolaGecerli(char[] parola) {
        if (parola.length < 12) {
            return false;
        }
        for (char karakter : parola) {
            if (!Character.isWhitespace(karakter)) {
                return true;
            }
        }
        return false;
    }

    private static byte[] turet(char[] parola, byte[] tuz) {
        PBEKeySpec ayarlar = new PBEKeySpec(parola, tuz, TUR_SAYISI, OZET_BIT);
        try {
            return SecretKeyFactory.getInstance(ALGORITMA).generateSecret(ayarlar).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Parola özeti üretilemedi.", e);
        } finally {
            ayarlar.clearPassword();
        }
    }
}
