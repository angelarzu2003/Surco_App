// Prueba que el OAEP del portero (SHA-256 + MGF1-SHA1) lo descifra Java igual que el Keystore de Android.
// 1) java OaepPrueba.java crear      -> escribe spki.b64 y privada.b64
// 2) node prueba/probar.mjs           -> escribe cifrado.b64 y esperado.hex
// 3) java OaepPrueba.java descifrar  -> compara
import java.nio.file.*;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

public class OaepPrueba {
    public static void main(String[] a) throws Exception {
        Path d = Paths.get("prueba", "java");
        if (a[0].equals("crear")) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair kp = g.generateKeyPair();
            Files.writeString(d.resolve("spki.b64"), Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()));
            Files.writeString(d.resolve("privada.b64"), Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded()));
            System.out.println("llaves de prueba creadas");
            return;
        }
        PrivateKey k = KeyFactory.getInstance("RSA").generatePrivate(
            new PKCS8EncodedKeySpec(Base64.getDecoder().decode(Files.readString(d.resolve("privada.b64")).trim())));
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        c.init(Cipher.DECRYPT_MODE, k, new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT));
        byte[] m = c.doFinal(Base64.getDecoder().decode(Files.readString(d.resolve("cifrado.b64")).trim()));
        String h = HexFormat.of().formatHex(m);
        boolean ok = h.equals(Files.readString(d.resolve("esperado.hex")).trim());
        System.out.println(ok ? "OAEP OK: Java descifra igual que el Keystore" : "OAEP MAL: " + h);
        System.exit(ok ? 0 : 1);
    }
}
