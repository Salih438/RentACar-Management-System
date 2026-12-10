import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class KiralamaTest {
    public static void main(String[] args) throws Exception {
        kontrol(!Files.exists(Path.of("salih.db")), "Testi boş bir klasörde çalıştırın.");
        if (args.length > 0 && args[0].equals("eski")) {
            eskiVeritabaniGecisi();
        }
        Veritabani.kurulumYap();
        kiralamaVeParolaKontrolleri();
        System.out.println("RentACar kurulum, parola ve kiralama kontrolleri geçti.");
    }

    private static void eskiVeritabaniGecisi() throws Exception {
        sql("CREATE TABLE kullanicilar (id INTEGER PRIMARY KEY, kullanici_adi TEXT UNIQUE, sifre TEXT, rol TEXT,"
                + " telefon TEXT, eposta TEXT, maas INTEGER, prim INTEGER, satis_adedi INTEGER, maas_durumu TEXT)");
        sql("CREATE TABLE satis_faturalari (id INTEGER PRIMARY KEY, musteri_adi TEXT, tc_no TEXT, ehliyet_no TEXT,"
                + " telefon TEXT, arac_model TEXT, kiralama_suresi INTEGER, toplam_tutar INTEGER, hasar_durumu TEXT,"
                + " islem_tarihi TEXT, personel TEXT)");
        sql("CREATE TABLE islem_gecmisi (id INTEGER PRIMARY KEY, kullanici_adi TEXT, tarih TEXT, islem_detayi TEXT)");
        sql("INSERT INTO kullanicilar (kullanici_adi, sifre, rol) VALUES"
                + " ('sistem_admin', '1234', 'Admin'), ('ali_personel', '1234', 'Personel'),"
                + " ('eski_personel', 'eski parola', 'Personel')");
        sql("INSERT INTO satis_faturalari (id, tc_no) VALUES (1, '99999999999')");
        sql("INSERT INTO islem_gecmisi (islem_detayi) VALUES"
                + " ('KİRALAMA: Sedan (Müşteri: Örnek - TC: 99999999999)')");

        Veritabani.kurulumYap();
        kontrol(Veritabani.kullaniciRolu("sistem_admin", "1234".toCharArray()) == null, "Demo admin kilitlenmeli");
        kontrol(Veritabani.kullaniciRolu("ali_personel", "1234".toCharArray()) == null, "Demo personel kilitlenmeli");
        String ozet = deger("SELECT sifre FROM kullanicilar WHERE kullanici_adi = 'eski_personel'");
        kontrol(!"eski parola".equals(ozet) && "Personel".equals(
                Veritabani.kullaniciRolu("eski_personel", "eski parola".toCharArray())), "Eski parola özetlenmeli ve çalışmalı");
        kontrol(deger("SELECT count(*) FROM islem_gecmisi WHERE islem_detayi LIKE '%99999999999%'").equals("0"),
                "Eski kimlik bilgisi logdan kaldırılmalı");
        kontrol(deger("SELECT islem_detayi FROM islem_gecmisi WHERE id = 1").equals("KİRALAMA: Sedan"),
                "Eski kiralama logunda araç bilgisi korunmalı");
        kontrol(deger("SELECT count(*) FROM satis_faturalari WHERE tc_no = '99999999999'").equals("1"),
                "Eski fatura korunmalı");
        Veritabani.kurulumYap();
        kontrol(ozet.equals(deger("SELECT sifre FROM kullanicilar WHERE kullanici_adi = 'eski_personel'")),
                "Yeniden başlatma parolayı ikinci kez özetlememeli");
    }

    private static void kiralamaVeParolaKontrolleri() throws Exception {
        char[] parola = "Benzersiz test parolası".toCharArray();
        kontrol(Veritabani.adminKurulumuGerekli() && Veritabani.ilkAdminiKur("sistem_admin", parola),
                "İlk yönetici kurulabilmeli");
        kontrol(!Veritabani.adminKurulumuGerekli() && !Veritabani.ilkAdminiKur("ikinci", parola),
                "İlk kurulum ikinci yönetici açmamalı");
        kontrol("Admin".equals(Veritabani.kullaniciRolu("sistem_admin", parola))
                && Veritabani.kullaniciRolu("sistem_admin", "yanlış".toCharArray()) == null,
                "Yalnızca doğru parola ile giriş yapılmalı");
        kontrol(!Parola.ozetle(parola).equals(Parola.ozetle(parola)), "Her parola kaydının tuzu ayrı olmalı");

        sql("INSERT INTO \"Oto_KAR_Araç_Kiralama\" (\"Model Türü\", \"Saatlik Fiyat\", \"Durum \")"
                + " VALUES ('Sedan', 100, 'Boşta'), ('Sedan', 100, 'Boşta')");
        kontrol(Veritabani.aracKirala(2, 90, 2, "Örnek", "", "", "", "sistem_admin")
                == Veritabani.KiralamaSonucu.ARAC_DEGISTI, "Güncel olmayan fiyatla işlem reddedilmeli");
        kontrol(Veritabani.aracKirala(2, 100, 0, "Örnek", "", "", "", "sistem_admin")
                == Veritabani.KiralamaSonucu.GECERSIZ_BILGI, "Sıfır saat reddedilmeli");

        var basla = new CountDownLatch(1);
        var havuz = Executors.newFixedThreadPool(2);
        try {
            var ilk = havuz.submit(() -> { basla.await(); return kirala(1); });
            var ikinci = havuz.submit(() -> { basla.await(); return kirala(1); });
            basla.countDown();
            var sonuclar = List.of(ilk.get(10, TimeUnit.SECONDS), ikinci.get(10, TimeUnit.SECONDS));
            kontrol(sonuclar.contains(Veritabani.KiralamaSonucu.BASARILI)
                    && sonuclar.contains(Veritabani.KiralamaSonucu.ARAC_DEGISTI), "Araç tek kez kiralanmalı");
        } finally {
            havuz.shutdownNow();
        }

        sql("CREATE TRIGGER test_log_hatasi BEFORE INSERT ON islem_gecmisi"
                + " BEGIN SELECT RAISE(ABORT, 'test log hatası'); END");
        try {
            kirala(2);
            throw new AssertionError("Log başarısız olunca kiralama da başarısız olmalı");
        } catch (SQLException beklenen) {
            kontrol(beklenen.getMessage().contains("test log hatası"), "Beklenen hata logdan gelmeli");
        }
        kontrol(deger("SELECT count(*) FROM satis_faturalari WHERE arac_id = 1 AND toplam_tutar = 240").equals("1"),
                "Başarılı aracın tek faturası olmalı");
        kontrol(deger("SELECT count(*) FROM satis_faturalari WHERE arac_id = 2").equals("0"),
                "Başarısız kiralama fatura bırakamaz");
        kontrol(deger("SELECT \"Durum \" FROM \"Oto_KAR_Araç_Kiralama\" WHERE \"İd\" = 2").equals("Boşta"),
                "Başarısız işlem aracı boşta bırakmalı");
        kontrol(deger("SELECT satis_adedi FROM kullanicilar WHERE kullanici_adi = 'sistem_admin'").equals("1"),
                "Sayaç yalnızca başarılı kiralamayı saymalı");
        kontrol(deger("SELECT count(*) FROM islem_gecmisi WHERE islem_detayi LIKE 'KİRALAMA: Araç #1, fatura #%'").equals("1"),
                "Log iç araç ve fatura numarası içermeli");
        kontrol(deger("SELECT count(*) FROM islem_gecmisi WHERE islem_detayi LIKE '%88888888888%'").equals("0"),
                "Yeni log müşteri kimliği içermemeli");
    }

    private static Veritabani.KiralamaSonucu kirala(int arac) throws SQLException {
        return Veritabani.aracKirala(arac, 100, 2, "Örnek kişi", "88888888888", "Ehliyet", "Telefon", "sistem_admin");
    }

    private static void sql(String sql) throws SQLException {
        try (Connection conn = DriverManager.getConnection(Veritabani.DB_URL); Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(sql);
        }
    }

    private static String deger(String sql) throws SQLException {
        try (Connection conn = DriverManager.getConnection(Veritabani.DB_URL);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            return rs.getString(1);
        }
    }

    private static void kontrol(boolean kosul, String mesaj) {
        if (!kosul) {
            throw new AssertionError(mesaj);
        }
    }
}
