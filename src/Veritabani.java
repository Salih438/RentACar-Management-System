import java.sql.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Set;

public class Veritabani {
    public static final String DB_URL = "jdbc:sqlite:salih.db";
    public static String aktifKullanici = "";
    public static String aktifRol = "";

    private static final int SEMA_SURUMU = 1;
    private static final String KILITLI_PAROLA = "!";
    private static final Set<String> ESKI_DEMO_HESAPLARI =
            Set.of("ali_personel", "ayse_mudur", "salih_patron", "sistem_admin");

    public static void kurulumYap() throws SQLException {
        try (Connection conn = DriverManager.getConnection(DB_URL);
             Statement stmt = conn.createStatement()) {

            stmt.execute("PRAGMA secure_delete = ON");
            conn.setAutoCommit(false);
            try {
                semayiHazirla(conn, stmt);
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    private static void semayiHazirla(Connection conn, Statement stmt) throws SQLException {
        // KRİTİK GÜVENLİK GÜNCELLEMESİ: kullanici_adi TEXT UNIQUE yapıldı!
        stmt.execute("CREATE TABLE IF NOT EXISTS kullanicilar (id INTEGER PRIMARY KEY AUTOINCREMENT, kullanici_adi TEXT UNIQUE, sifre TEXT, rol TEXT, telefon TEXT, eposta TEXT, maas INTEGER, prim INTEGER, satis_adedi INTEGER, maas_durumu TEXT)");

        stmt.execute("CREATE TABLE IF NOT EXISTS \"Oto_KAR_Araç_Kiralama\" (\"İd\" INTEGER PRIMARY KEY, \"Model Türü\" TEXT, \"Saatlik Fiyat\" INTEGER, \"Durum \" TEXT, \"Temizlik\" TEXT, \"Sigorta_Bakim\" TEXT, \"Hasar\" TEXT)");
        stmt.execute("CREATE TABLE IF NOT EXISTS islem_gecmisi (id INTEGER PRIMARY KEY AUTOINCREMENT, kullanici_adi TEXT, tarih TEXT, islem_detayi TEXT)");

        // GÜNCELLENEN TABLO: satis_faturalari (tc_no ve ehliyet_no eklendi)
        stmt.execute("CREATE TABLE IF NOT EXISTS satis_faturalari ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "musteri_adi TEXT, "
                + "tc_no TEXT, "
                + "ehliyet_no TEXT, "
                + "telefon TEXT, "
                + "arac_model TEXT, "
                + "kiralama_suresi INTEGER, "
                + "toplam_tutar INTEGER, "
                + "hasar_durumu TEXT, "
                + "islem_tarihi TEXT, "
                + "personel TEXT)");

        // Sürüm kontrolünden önce yazma sırasını alarak iki açılışın
        // aynı veritabanı geçişini birbirinden bağımsız başlatmasını önle.
        stmt.executeUpdate("UPDATE kullanicilar SET id = id WHERE 0");
        int surum;
        try (ResultSet sonuc = stmt.executeQuery("PRAGMA user_version")) {
            surum = sonuc.getInt(1);
        }
        if (surum > SEMA_SURUMU) {
            throw new SQLException("Bu veritabanı daha yeni bir uygulama sürümüyle oluşturulmuş.");
        }
        if (surum == 0) {
            eskiVerileriTasi(conn, stmt);
            stmt.execute("PRAGMA user_version = " + SEMA_SURUMU);
        }
    }

    private static void eskiVerileriTasi(Connection conn, Statement stmt) throws SQLException {
        stmt.execute("ALTER TABLE satis_faturalari ADD COLUMN arac_id INTEGER");
        stmt.execute("CREATE INDEX idx_fatura_arac ON satis_faturalari(arac_id, id)");
        stmt.executeUpdate(
                "UPDATE islem_gecmisi"
                + " SET islem_detayi = substr(islem_detayi, 1, instr(islem_detayi, ' (Müşteri: ') - 1)"
                + " WHERE islem_detayi LIKE 'KİRALAMA: %' AND instr(islem_detayi, ' (Müşteri: ') > 0"
        );

        List<Integer> kullaniciIdleri = new ArrayList<>();
        try (ResultSet rs = stmt.executeQuery("SELECT id FROM kullanicilar")) {
            while (rs.next()) {
                kullaniciIdleri.add(rs.getInt(1));
            }
        }
        try (PreparedStatement sec = conn.prepareStatement("SELECT kullanici_adi, sifre FROM kullanicilar WHERE id = ?");
             PreparedStatement guncelle = conn.prepareStatement("UPDATE kullanicilar SET sifre = ? WHERE id = ?")) {
            for (int id : kullaniciIdleri) {
                sec.setInt(1, id);
                String yeniKayit = KILITLI_PAROLA;
                try (ResultSet rs = sec.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("Kullanıcı geçiş sırasında bulunamadı.");
                    }
                    String eskiParola = rs.getString("sifre");
                    boolean demoParolasi = ESKI_DEMO_HESAPLARI.contains(rs.getString("kullanici_adi"))
                            && "1234".equals(eskiParola);
                    if (eskiParola != null && !eskiParola.isEmpty() && !demoParolasi) {
                        char[] parola = eskiParola.toCharArray();
                        try {
                            yeniKayit = Parola.ozetle(parola);
                        } finally {
                            Arrays.fill(parola, '\0');
                        }
                    }
                }
                guncelle.setString(1, yeniKayit);
                guncelle.setInt(2, id);
                guncelle.executeUpdate();
            }
        }
    }

    static String kullaniciRolu(String kullanici, char[] parola) throws SQLException {
        try (Connection conn = DriverManager.getConnection(DB_URL);
             PreparedStatement sec = conn.prepareStatement(
                     "SELECT rol, sifre FROM kullanicilar WHERE kullanici_adi = ?")) {
            sec.setString(1, kullanici);
            try (ResultSet rs = sec.executeQuery()) {
                return rs.next() && Parola.dogrula(parola, rs.getString("sifre")) ? rs.getString("rol") : null;
            }
        }
    }

    static boolean adminKurulumuGerekli() throws SQLException {
        try (Connection conn = DriverManager.getConnection(DB_URL);
             PreparedStatement sec = conn.prepareStatement(
                     "SELECT 1 FROM kullanicilar WHERE rol = 'Admin' AND sifre <> ? LIMIT 1")) {
            sec.setString(1, KILITLI_PAROLA);
            try (ResultSet rs = sec.executeQuery()) {
                return !rs.next();
            }
        }
    }

    static boolean ilkAdminiKur(String kullanici, char[] parola) throws SQLException {
        if (kullanici.isBlank() || !Parola.yeniParolaGecerli(parola)) {
            return false;
        }
        String sql = "INSERT INTO kullanicilar (kullanici_adi, sifre, rol, maas, prim, satis_adedi, maas_durumu)"
                + " SELECT ?, ?, 'Admin', 0, 0, 0, 'Bekliyor'"
                + " WHERE NOT EXISTS (SELECT 1 FROM kullanicilar WHERE rol = 'Admin' AND sifre <> ?)"
                + " ON CONFLICT(kullanici_adi) DO UPDATE SET sifre = excluded.sifre"
                + " WHERE kullanicilar.rol = 'Admin' AND kullanicilar.sifre = ?";
        try (Connection conn = DriverManager.getConnection(DB_URL);
             PreparedStatement kaydet = conn.prepareStatement(sql)) {
            kaydet.setString(1, kullanici);
            kaydet.setString(2, Parola.ozetle(parola));
            kaydet.setString(3, KILITLI_PAROLA);
            kaydet.setString(4, KILITLI_PAROLA);
            return kaydet.executeUpdate() == 1;
        }
    }

    enum KiralamaSonucu {
        BASARILI, ARAC_DEGISTI, GECERSIZ_BILGI
    }

    static KiralamaSonucu aracKirala(int aracId, int saatlikFiyat, int sure, String musteri,
                                    String tcNo, String ehliyetNo, String telefon, String personel) throws SQLException {
        if (sure <= 0 || saatlikFiyat < 0 || musteri.isBlank()) {
            return KiralamaSonucu.GECERSIZ_BILGI;
        }
        long araToplam = (long) saatlikFiyat * sure;
        long toplam = araToplam + araToplam / 5;
        if (toplam > Integer.MAX_VALUE) {
            return KiralamaSonucu.GECERSIZ_BILGI;
        }

        String araciAyir = "UPDATE \"Oto_KAR_Araç_Kiralama\" SET \"Durum \" = 'Kiralamada'"
                + " WHERE \"İd\" = ? AND \"Durum \" = 'Boşta' AND \"Saatlik Fiyat\" = ?";
        String faturaOlustur = "INSERT INTO satis_faturalari (arac_id, musteri_adi, tc_no, ehliyet_no, telefon,"
                + " arac_model, kiralama_suresi, toplam_tutar, hasar_durumu, islem_tarihi, personel)"
                + " SELECT \"İd\", ?, ?, ?, ?, \"Model Türü\", ?, ?, \"Hasar\", ?, ?"
                + " FROM \"Oto_KAR_Araç_Kiralama\" WHERE \"İd\" = ?";
        String satisiSay = "UPDATE kullanicilar SET satis_adedi = COALESCE(satis_adedi, 0) + 1"
                + " WHERE kullanici_adi = ?";

        try (Connection conn = DriverManager.getConnection(DB_URL);
             PreparedStatement arac = conn.prepareStatement(araciAyir);
             PreparedStatement fatura = conn.prepareStatement(faturaOlustur, Statement.RETURN_GENERATED_KEYS);
             PreparedStatement sayac = conn.prepareStatement(satisiSay)) {
            conn.setAutoCommit(false);
            try {
                arac.setInt(1, aracId);
                arac.setInt(2, saatlikFiyat);
                if (arac.executeUpdate() != 1) {
                    conn.rollback();
                    return KiralamaSonucu.ARAC_DEGISTI;
                }

                String tarih = new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date());
                fatura.setString(1, musteri);
                fatura.setString(2, tcNo);
                fatura.setString(3, ehliyetNo);
                fatura.setString(4, telefon);
                fatura.setInt(5, sure);
                fatura.setInt(6, (int) toplam);
                fatura.setString(7, tarih);
                fatura.setString(8, personel);
                fatura.setInt(9, aracId);
                if (fatura.executeUpdate() != 1) {
                    throw new SQLException("Kiralama faturası oluşturulamadı.");
                }

                sayac.setString(1, personel);
                if (sayac.executeUpdate() != 1) {
                    throw new SQLException("Kiralama personeli bulunamadı.");
                }
                try (ResultSet kimlik = fatura.getGeneratedKeys()) {
                    if (!kimlik.next()) {
                        throw new SQLException("Fatura numarası alınamadı.");
                    }
                    logYaz(conn, personel, tarih, "KİRALAMA: Araç #" + aracId + ", fatura #" + kimlik.getInt(1));
                }
                conn.commit();
                return KiralamaSonucu.BASARILI;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public static void sistemeLogYaz(String islemDetayi) {
        String tarih = new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date());
        try (Connection conn = DriverManager.getConnection(DB_URL)) {
            logYaz(conn, aktifKullanici, tarih, islemDetayi);
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    private static void logYaz(Connection conn, String kullanici, String tarih, String islemDetayi)
            throws SQLException {
        try (PreparedStatement pstmt = conn.prepareStatement(
                "INSERT INTO islem_gecmisi (kullanici_adi, tarih, islem_detayi) VALUES (?, ?, ?)")) {
            pstmt.setString(1, kullanici);
            pstmt.setString(2, tarih);
            pstmt.setString(3, islemDetayi);
            if (pstmt.executeUpdate() != 1) {
                throw new SQLException("İşlem kaydı oluşturulamadı.");
            }
        }
    }
}
