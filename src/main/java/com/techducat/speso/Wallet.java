package com.techducat.speso;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.spec.*;
import java.util.*;

/**
 * A keypair in a file.
 *
 * With a password the private key is encrypted: PBKDF2-HMAC-SHA256 (200k iterations, random
 * salt) derives an AES-256 key, and AES-GCM encrypts the key with the public key as
 * authenticated data. A wrong password or any tampering makes decryption fail.
 * With a null password the key is stored in the clear (used only for node identity keys,
 * which hold no funds, and for tests).
 *
 * Losing the file or the password loses the spesmiloj. There is no recovery.
 */
final class Wallet {
    private static final String ENC = "SPESO-WALLET-ENC-1", PLAIN = "SPESO-WALLET-PLAIN-1";
    private static final int ITER = Integer.getInteger("speso.pbkdf2", 200_000);

    final PrivateKey priv;
    final String pubB64;
    final String address;

    private Wallet(PrivateKey priv, String pubB64) {
        this.priv = priv; this.pubB64 = pubB64; this.address = Crypto.address(pubB64);
    }

    // ---------------------------------------------------------------- file handling

    static Wallet loadOrCreate(String file, char[] password) throws IOException, GeneralSecurityException {
        Path p = Paths.get(file).toAbsolutePath();
        if (Files.exists(p)) return load(p, password);
        Files.createDirectories(p.getParent());

        KeyPair kp = Crypto.newKeyPair();
        String pub = Crypto.b64(kp.getPublic().getEncoded());
        byte[] pkcs8 = kp.getPrivate().getEncoded();
        List<String> lines;
        if (password == null) {
            lines = List.of(PLAIN, pub, Crypto.b64(pkcs8));
        } else {
            byte[] salt = new byte[16], iv = new byte[12];
            SecureRandom rnd = new SecureRandom();
            rnd.nextBytes(salt); rnd.nextBytes(iv);
            Cipher c = cipher(Cipher.ENCRYPT_MODE, deriveKey(password, salt, ITER), iv, pub);
            lines = List.of(ENC, String.valueOf(ITER), Crypto.b64(salt), Crypto.b64(iv), pub, Crypto.b64(c.doFinal(pkcs8)));
        }
        // Create the file already private (0600). Setting permissions after writing would leave a window
        // in which the key file is readable by others under a permissive umask.
        try {
            Files.createFile(p, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {                 // non-POSIX filesystem
            Files.createFile(p);
        }
        // From here the file is ours. If writing fails half way (disk full, I/O error) remove it: an empty or partial
        // wallet file would otherwise block the next "create" and could never be opened. force() makes the key
        // reach the disk before we report success, because a wallet that vanishes in a crash is lost funds.
        try {
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap((String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
            try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(p, StandardOpenOption.WRITE)) {
                while (buf.hasRemaining()) ch.write(buf);
                ch.force(true);
            }
        } catch (IOException | RuntimeException e) {
            try { Files.deleteIfExists(p); } catch (IOException ignored) { /* keep the original error */ }
            throw e;
        }
        return new Wallet(toPrivate(pkcs8), pub);
    }

    private static Wallet load(Path p, char[] password) throws IOException, GeneralSecurityException {
        List<String> l = Files.readAllLines(p, StandardCharsets.UTF_8);
        if (l.isEmpty()) throw new GeneralSecurityException("empty wallet file");
        try {
            return parse(l, password);
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {      // truncated or hand-edited file
            throw new GeneralSecurityException("malformed wallet file " + p);
        }
    }

    private static Wallet parse(List<String> l, char[] password) throws GeneralSecurityException {
        switch (l.get(0)) {
            case PLAIN -> { return new Wallet(toPrivate(Crypto.unb64(l.get(2))), l.get(1)); }
            case ENC -> {
                if (password == null) throw new GeneralSecurityException("wallet is encrypted: password required");
                int iter = Integer.parseInt(l.get(1));
                byte[] salt = Crypto.unb64(l.get(2)), iv = Crypto.unb64(l.get(3));
                String pub = l.get(4);
                try {
                    byte[] pkcs8 = cipher(Cipher.DECRYPT_MODE, deriveKey(password, salt, iter), iv, pub)
                            .doFinal(Crypto.unb64(l.get(5)));
                    return new Wallet(toPrivate(pkcs8), pub);
                } catch (AEADBadTagException e) {
                    throw new GeneralSecurityException("wrong password or corrupted wallet");
                }
            }
            default -> throw new GeneralSecurityException("unknown wallet format");
        }
    }

    private static SecretKey deriveKey(char[] pw, byte[] salt, int iter) throws GeneralSecurityException {
        byte[] k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(pw, salt, iter, 256)).getEncoded();
        return new SecretKeySpec(k, "AES");
    }

    private static Cipher cipher(int mode, SecretKey key, byte[] iv, String aad) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, iv));
        c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        return c;
    }

    private static PrivateKey toPrivate(byte[] pkcs8) throws GeneralSecurityException {
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    }

    /**
     * For a NEW wallet whose password was typed (not taken from the environment): ask a second time and compare.
     * A typo here would lock the funds away for good, since there is no recovery. Clears `typed` on a mismatch.
     */
    static void confirmOnConsole(char[] typed) throws GeneralSecurityException {
        java.io.Console con = System.console();
        if (con == null) return;
        char[] again = con.readPassword("repeat password: ");
        boolean same = again != null && Arrays.equals(typed, again);
        if (again != null) Arrays.fill(again, '\0');
        if (!same) {
            Arrays.fill(typed, '\0');
            throw new GeneralSecurityException("the two passwords differ; no wallet was created");
        }
    }

    // ---------------------------------------------------------------- building transactions

    /**
     * The network id signatures are bound to. A full node signs for its own (Params.NETWORK_ID). A thin wallet runs in a
     * separate JVM that does not know the publisher list the id is derived from, so Cli sets this to the id its node reports.
     */
    volatile String networkId;       // null = this JVM's own Params.NETWORK_ID (resolved lazily: tests build wallets before Params is configured)

    private Transaction sign(char kind, String to, long amount, long aux, long fee, long seq, String data) {
        Transaction t = new Transaction(pubB64, kind, to, amount, aux, fee, seq, data, null);
        return t.withSig(Crypto.sign(priv, (networkId != null ? t.signingText(networkId) : t.signingText())));
    }

    /** Pay `amount` spesoj. */
    Transaction pay(String to, long amount, long fee, long seq) {
        return sign(Transaction.PAY, to, amount, 0, fee, seq, "-");
    }

    /** Pay `gbuAmount` thousandths of a GBU, converted to spesoj at the chain's rate, costing at most `maxSpesoj`. */
    Transaction payGbu(String to, long gbuAmount, long maxSpesoj, long fee, long seq) {
        return sign(Transaction.PAY_GBU, to, gbuAmount, maxSpesoj, fee, seq, "-");
    }

    /** The address stored in a wallet file, WITHOUT decrypting it (the public key is stored in clear). Null if absent/unreadable. */
    static String addressOf(String file) {
        try {
            List<String> l = Files.readAllLines(Paths.get(file), StandardCharsets.UTF_8);
            if (l.isEmpty()) return null;
            String pub = l.get(0).equals(PLAIN) ? l.get(1) : l.get(0).equals(ENC) ? l.get(4) : null;
            return pub == null ? null : Crypto.address(pub);
        } catch (Exception e) { return null; }
    }

    /** Publish my reading of the economy (indicators in hundredths). Weighted by my balance; ratifies or vetoes, never sets. */
    Transaction report(long[] indicators, long fee, long seq) {
        return sign(Transaction.REPORT, "-", 0, 0, fee, seq, EconomyIndex.encode(indicators));
    }

    /** Publisher only: sign the data. Invalid from any address not in Params.PUBLISHERS. Fee may be 0. */
    Transaction attest(long[] indicators, long fee, long seq) {
        return sign(Transaction.ATTEST, "-", 0, 0, fee, seq, EconomyIndex.encode(indicators));
    }

    /** Publisher only: sign the market value of one spesmilo, in score units (10000 == 1 GBU). */
    Transaction quote(long marketScore, long fee, long seq) {
        return sign(Transaction.QUOTE, "-", 0, 0, fee, seq, Long.toString(marketScore));
    }
}
