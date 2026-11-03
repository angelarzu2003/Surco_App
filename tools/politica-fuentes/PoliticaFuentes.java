import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * Firma la política de fuentes de Sonora (ver README de esta carpeta). Sin dependencias: java PoliticaFuentes.java ...
 *   generar-llave <archivo>                  crea la llave privada e imprime la pública (va en StreamingConfig)
 *   firmar <llave> <politica.json> <salida>  escribe el sobre que se publica en sonora-releases
 */
public final class PoliticaFuentes {
    private static final int RAW_PUBLIC_KEY_BYTES = 32;

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("generar-llave")) {
            generate(Path.of(args[1]));
        } else if (args.length == 4 && args[0].equals("firmar")) {
            sign(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
        } else {
            System.err.println("Uso: generar-llave <archivo> | firmar <llave> <politica.json> <salida>");
            System.exit(2);
        }
    }

    private static void generate(Path file) throws Exception {
        if (Files.exists(file)) throw new IllegalStateException("Ya existe: no se reemplaza una llave en uso. " + file);
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Files.write(file, pair.getPrivate().getEncoded());
        byte[] encoded = pair.getPublic().getEncoded();
        byte[] raw = Arrays.copyOfRange(encoded, encoded.length - RAW_PUBLIC_KEY_BYTES, encoded.length);
        System.out.println(Base64.getEncoder().encodeToString(raw));
    }

    private static void sign(Path keyFile, Path policy, Path output) throws Exception {
        PrivateKey key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(keyFile)));
        byte[] payload = Files.readAllBytes(policy);
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(key);
        signer.update(payload);
        String envelope = "{\"payload\":\"" + Base64.getEncoder().encodeToString(payload)
            + "\",\"signature\":\"" + Base64.getEncoder().encodeToString(signer.sign()) + "\"}\n";
        Files.writeString(output, envelope);
    }
}
