package app.stark.alfred;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class Vault {
  private static synchronized SecretKey key() throws Exception {
    KeyStore k = KeyStore.getInstance("AndroidKeyStore");
    k.load(null);
    if (k.containsAlias("vault")) return (SecretKey) k.getKey("vault", null);
    KeyGenerator g = KeyGenerator.getInstance("AES", "AndroidKeyStore");
    g.init(
        new KeyGenParameterSpec.Builder("vault", 3)
            .setBlockModes("GCM")
            .setEncryptionPaddings("NoPadding")
            .build());
    return g.generateKey();
  }

  static void set(Context c, String name, String value) throws Exception {
    Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
    x.init(Cipher.ENCRYPT_MODE, key());
    x.updateAAD(name.getBytes(StandardCharsets.UTF_8));
    String data =
        Base64.encodeToString(x.getIV(), 2)
            + "."
            + Base64.encodeToString(x.doFinal(value.getBytes(StandardCharsets.UTF_8)), 2);
    if (!c.getSharedPreferences("vault", 0).edit().putString(name, data).commit())
      throw new java.io.IOException();
  }

  static String get(Context c, String name, String fallback) throws Exception {
    String s = c.getSharedPreferences("vault", 0).getString(name, null);
    if (s == null) return fallback;
    String[] parts = s.split("\\.");
    Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
    x.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(parts[0], 2)));
    x.updateAAD(name.getBytes(StandardCharsets.UTF_8));
    return new String(x.doFinal(Base64.decode(parts[1], 2)), StandardCharsets.UTF_8);
  }
}
