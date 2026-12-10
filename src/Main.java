import java.sql.SQLException;
import java.util.Arrays;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

public class Main {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JOptionPane ilerleme = new JOptionPane("Veritabanı hazırlanıyor…", JOptionPane.INFORMATION_MESSAGE,
                    JOptionPane.DEFAULT_OPTION, null, new Object[]{});
            JDialog pencere = ilerleme.createDialog("Anadolu Lojistik");
            pencere.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
            new SwingWorker<Boolean, Void>() {
                @Override
                protected Boolean doInBackground() throws SQLException {
                    Veritabani.kurulumYap();
                    return Veritabani.adminKurulumuGerekli();
                }

                @Override
                protected void done() {
                    pencere.dispose();
                    try {
                        if (!get() || ilkAdminiOlustur()) {
                            new GirisEkrani().setVisible(true);
                        }
                    } catch (Exception e) {
                        JOptionPane.showMessageDialog(null, "Veritabanı hazırlanamadı. Dosya erişimini ve sürümünü kontrol edin.",
                                "Kurulum hatası", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
            pencere.setVisible(true);
        });
    }

    private static boolean ilkAdminiOlustur() throws SQLException {
        JTextField kullanici = new JTextField("sistem_admin");
        JPasswordField parolaKutusu = new JPasswordField();
        JPasswordField tekrarKutusu = new JPasswordField();
        Object[] form = {
                new JLabel("İlk yönetici hesabı için en az 12 karakterli parola belirleyin."),
                "Kullanıcı adı", kullanici, "Parola", parolaKutusu, "Parola tekrar", tekrarKutusu
        };

        while (JOptionPane.showConfirmDialog(null, form, "İlk yönetici kurulumu",
                JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            char[] parola = parolaKutusu.getPassword();
            char[] tekrar = tekrarKutusu.getPassword();
            parolaKutusu.setText("");
            tekrarKutusu.setText("");
            try {
                if (!Veritabani.adminKurulumuGerekli()) {
                    return true;
                }
                if (!Arrays.equals(parola, tekrar) || !Parola.yeniParolaGecerli(parola)) {
                    JOptionPane.showMessageDialog(null, "Parolalar eşleşmeli ve parola en az 12 karakter olmalı.");
                } else if (Veritabani.ilkAdminiKur(kullanici.getText().trim(), parola)) {
                    return true;
                } else {
                    JOptionPane.showMessageDialog(null, "Boşta olan veya kilitli bir yöneticiye ait kullanıcı adı girin.");
                }
            } finally {
                Arrays.fill(parola, '\0');
                Arrays.fill(tekrar, '\0');
            }
        }
        return false;
    }
}
