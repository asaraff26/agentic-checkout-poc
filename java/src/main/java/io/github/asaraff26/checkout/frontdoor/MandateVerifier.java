package io.github.asaraff26.checkout.frontdoor;

import io.github.asaraff26.checkout.domain.Mandate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * AP2 mandate checks: proof that a human approved this purchase.
 *
 * <p>Simplified for the POC. Real AP2 mandates are signed verifiable credentials; here the
 * signature is an HMAC with a dev-only key so the checks (signature, merchant, amount, expiry) can
 * be exercised end to end. Replace {@link #sign} and the signature check with real credential
 * verification (AP2 sample code) before trusting anything.
 */
public final class MandateVerifier {
    private final String merchantId;
    private final String key;

    public MandateVerifier(String merchantId, String key) {
        this.merchantId = merchantId;
        this.key = key;
    }

    /** Test helper: plays the user's device / credentials provider. */
    public static Mandate sign(Mandate mandate, String key) {
        return mandate.withSignature(hmac(mandate, key));
    }

    /** An empty list means the mandate covers this amount at this merchant right now. */
    public List<String> problems(Mandate mandate, long amountCents) {
        if (mandate == null) {
            return List.of("agent order without a mandate");
        }
        List<String> found = new ArrayList<>();
        if (!mandate.type().equals("cart") && !mandate.type().equals("intent")) {
            found.add("unknown mandate type " + mandate.type());
        }
        boolean signatureOk = MessageDigest.isEqual(
                hmac(mandate, key).getBytes(StandardCharsets.UTF_8),
                String.valueOf(mandate.signature()).getBytes(StandardCharsets.UTF_8));
        if (!signatureOk) {
            found.add("mandate signature invalid");
        }
        if (!merchantId.equals(mandate.merchantId())) {
            found.add("mandate is for a different merchant");
        }
        if (!mandate.expiresAt().isAfter(Instant.now())) {
            found.add("mandate expired");
        }
        if (amountCents > mandate.maxAmountCents()) {
            found.add("amount exceeds mandate limit");
        }
        if (mandate.type().equals("cart") && !mandate.humanPresent()) {
            found.add("cart mandate requires the human to be present");
        }
        return found;
    }

    private static String hmac(Mandate m, String key) {
        String payload = String.join("|", m.type(), m.merchantId(), Long.toString(m.maxAmountCents()),
                m.currency(), m.expiresAt().toString(), Boolean.toString(m.humanPresent()));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException err) {
            throw new IllegalStateException(err);
        }
    }
}
