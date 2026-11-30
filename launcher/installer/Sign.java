import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Signs launcher updates with Ed25519. The private key never goes into the repository; the launcher only carries the
 * public one and installs nothing whose signature doesn't check out.
 *
 *     java Sign.java keygen <folder>          writes update-key.pk8 (keep it secret) and update-key.pub
 *     java Sign.java sign <key.pk8> <file>     writes <file>.sig
 */
public class Sign {
	public static void main(String[] args) throws Exception {
		switch (args[0]) {
			case "keygen" -> {
				Path folder = Path.of(args[1]);
				Files.createDirectories(folder);
				Path secret = folder.resolve("update-key.pk8");
				if (Files.exists(secret)) throw new IllegalStateException(secret + " already exists; a new key would orphan every installed launcher");
				KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
				Files.write(secret, pair.getPrivate().getEncoded());
				String publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
				Files.writeString(folder.resolve("update-key.pub"), publicKey + "\n", StandardCharsets.US_ASCII);
				System.out.println(publicKey);
			}
			case "sign" -> {
				var key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(Path.of(args[1]))));
				Signature signer = Signature.getInstance("Ed25519");
				signer.initSign(key);
				signer.update(Files.readAllBytes(Path.of(args[2])));
				Files.writeString(Path.of(args[2] + ".sig"), Base64.getEncoder().encodeToString(signer.sign()) + "\n", StandardCharsets.US_ASCII);
			}
			default -> throw new IllegalArgumentException("keygen <folder> | sign <key.pk8> <file>");
		}
	}
}
