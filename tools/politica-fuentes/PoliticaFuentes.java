import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Firma la política de fuentes y los manifiestos de los modelos de Surco (ver README de esta carpeta):
 *   generar-llave <archivo>                  crea la llave Ed25519 e imprime la pública (va en StreamingConfig)
 *   generar-llave-cuantica <carpeta>         crea la llave ML-DSA-87 e imprime el SHA-256 de la pública (StreamingConfig)
 *   firmar <llave> <politica.json> <salida>  escribe el sobre que se publica en sonora-releases
 *
 * "firmar" pone las dos firmas si junto a la llave Ed25519 está la ML-DSA. Esa usa Bouncy Castle, el mismo archivo que la
 * app: Gradle ya lo bajó al compilar (el Java de Android Studio todavía no trae ML-DSA).
 */
public final class PoliticaFuentes {
    private static final int RAW_PUBLIC_KEY_BYTES = 32;
    private static final int RAW_ML_DSA_KEY_BYTES = 2592;
    private static final String ML_DSA = "ML-DSA-87";
    private static final String ML_DSA_PRIVATE = "firma-ml-dsa.pk8";
    private static final String ML_DSA_PUBLIC = "firma-ml-dsa.pub";
    /** El de gradle/verification-metadata.xml: con otro archivo no se firma. */
    private static final String BOUNCY_CASTLE = "bcprov-jdk18on-1.86.jar";
    private static final String BOUNCY_CASTLE_SHA256 = "2af190b300cbb0b35e248ccf5f4a06b6072030aeb3da7a98ec73abe5b4cb371f";

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("generar-llave")) {
            generate(Path.of(args[1]));
        } else if (args.length == 2 && args[0].equals("generar-llave-cuantica")) {
            generateMlDsa(Path.of(args[1]));
        } else if (args.length == 4 && args[0].equals("firmar")) {
            sign(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
        } else {
            System.err.println("Uso: generar-llave <archivo> | generar-llave-cuantica <carpeta> | firmar <llave> <politica.json> <salida>");
            System.exit(2);
        }
    }

    private static void generate(Path file) throws Exception {
        requireNew(file);
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Files.write(file, pair.getPrivate().getEncoded());
        System.out.println(base64(raw(pair.getPublic(), RAW_PUBLIC_KEY_BYTES)));
    }

    private static void generateMlDsa(Path folder) throws Exception {
        requireNew(folder.resolve(ML_DSA_PRIVATE));
        requireNew(folder.resolve(ML_DSA_PUBLIC));
        KeyPair pair = KeyPairGenerator.getInstance(ML_DSA, bouncyCastle()).generateKeyPair();
        Files.createDirectories(folder);
        Files.write(folder.resolve(ML_DSA_PRIVATE), pair.getPrivate().getEncoded());
        Files.write(folder.resolve(ML_DSA_PUBLIC), pair.getPublic().getEncoded());
        System.out.println(base64(sha256(raw(pair.getPublic(), RAW_ML_DSA_KEY_BYTES))));
    }

    private static void requireNew(Path file) {
        if (Files.exists(file)) throw new IllegalStateException("Ya existe: no se reemplaza una llave en uso. " + file);
    }

    private static void sign(Path keyFile, Path policy, Path output) throws Exception {
        PrivateKey key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(keyFile)));
        byte[] payload = Files.readAllBytes(policy);
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(key);
        signer.update(payload);
        String envelope = "{\"payload\":\"" + base64(payload) + "\",\"signature\":\"" + base64(signer.sign()) + "\"";
        Path folder = keyFile.toAbsolutePath().getParent();
        if (Files.exists(folder.resolve(ML_DSA_PRIVATE))) {
            envelope += signMlDsa(folder, payload);
        } else {
            System.err.println("Aviso: solo va la firma Ed25519 (no está " + folder.resolve(ML_DSA_PRIVATE) + ").");
        }
        Files.writeString(output, envelope + "}\n");
    }

    private static String signMlDsa(Path folder, byte[] payload) throws Exception {
        Provider provider = bouncyCastle();
        KeyFactory keys = KeyFactory.getInstance(ML_DSA, provider);
        PublicKey publicKey = keys.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(folder.resolve(ML_DSA_PUBLIC))));
        Signature signer = Signature.getInstance(ML_DSA, provider);
        signer.initSign(keys.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(folder.resolve(ML_DSA_PRIVATE)))));
        signer.update(payload);
        byte[] signature = signer.sign();
        // Que las dos mitades sean de la misma llave: si no, ningún teléfono aceptaría el sobre.
        signer.initVerify(publicKey);
        signer.update(payload);
        if (!signer.verify(signature)) throw new IllegalStateException(ML_DSA_PUBLIC + " no es la pareja de " + ML_DSA_PRIVATE);
        return ",\"mldsaKey\":\"" + base64(raw(publicKey, RAW_ML_DSA_KEY_BYTES)) + "\",\"mldsaSignature\":\"" + base64(signature) + "\"";
    }

    private static Provider bouncyCastle() throws Exception {
        String home = System.getenv("GRADLE_USER_HOME");
        Path gradle = home != null ? Path.of(home) : Path.of(System.getProperty("user.home"), ".gradle");
        Path versions = gradle.resolve("caches/modules-2/files-2.1/org.bouncycastle/bcprov-jdk18on/1.86");
        List<Path> found = List.of();
        if (Files.isDirectory(versions)) {
            try (Stream<Path> files = Files.walk(versions)) {
                found = files.filter(file -> file.getFileName().toString().equals(BOUNCY_CASTLE)).toList();
            }
        }
        if (found.isEmpty()) throw new IllegalStateException("Falta " + BOUNCY_CASTLE + ": compila Surco una vez para que Gradle lo baje.");
        if (!HexFormat.of().formatHex(sha256(Files.readAllBytes(found.get(0)))).equals(BOUNCY_CASTLE_SHA256)) {
            throw new IllegalStateException("No es el Bouncy Castle esperado: " + found.get(0));
        }
        URLClassLoader loader = new URLClassLoader(new URL[] {found.get(0).toUri().toURL()});
        return (Provider) loader.loadClass("org.bouncycastle.jce.provider.BouncyCastleProvider").getDeclaredConstructor().newInstance();
    }

    /** La llave sin el envoltorio X.509, que va siempre delante. */
    private static byte[] raw(PublicKey key, int bytes) {
        byte[] encoded = key.getEncoded();
        return Arrays.copyOfRange(encoded, encoded.length - bytes, encoded.length);
    }

    private static byte[] sha256(byte[] bytes) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(bytes);
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }
}
