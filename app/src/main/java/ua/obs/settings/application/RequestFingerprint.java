package ua.obs.settings.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import ua.obs.settings.domain.ChangeItem;

/** SHA-256 of the canonical payload, so a retried key is matched against what it was first used for. */
final class RequestFingerprint {
    private RequestFingerprint() { }

    static String of(List<ChangeItem> items, String reason) {
        var canonical = new StringBuilder();
        for (var item : items) canonical.append(item.canonical()).append('\n');
        canonical.append(reason == null ? "" : reason.strip());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
