package com.wesbos.homehq;

import android.content.Context;
import java.io.*;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.Date;
import javax.net.ssl.*;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.jcajce.*;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

/** Per-frame certificate authority and server keys, kept in app-private storage. */
final class FrameTls {
  private final File directory;
  private final char[] password = "frame-private-keystore".toCharArray();
  private final Provider provider = new BouncyCastleProvider();
  private final SecureRandom random = new SecureRandom();
  private KeyStore authority;
  private X509Certificate root;
  private String address;
  private SSLContext context;
  private Date leafExpiry;

  FrameTls(Context ctx) { directory = new File(ctx.getFilesDir(), "lan-tls"); }

  private KeyPair newKey() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    return generator.generateKeyPair();
  }

  private void store(KeyStore keys, File file) throws Exception {
    File temporary = new File(directory, file.getName() + ".tmp");
    try (FileOutputStream out = new FileOutputStream(temporary)) {
      keys.store(out, password);
      out.getFD().sync();
    }
    if (!temporary.renameTo(file)) throw new IOException("Cannot save TLS keys");
  }

  private KeyStore load(File file) throws Exception {
    KeyStore keys = KeyStore.getInstance("PKCS12");
    try (InputStream in = new FileInputStream(file)) { keys.load(in, password); }
    return keys;
  }

  private X509Certificate certificate(KeyPair key, String ip) throws Exception {
    boolean ca = ip == null;
    X500Name subject = new X500Name(ca ? "CN=HomeHQ Frame CA" : "CN=HomeHQ Frame");
    X500Name issuer = ca ? subject : new X500Name(root.getSubjectX500Principal().getName());
    long now = System.currentTimeMillis();
    JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(issuer,
        new BigInteger(128, random).add(BigInteger.ONE), new Date(now - 86400000L),
        new Date(now + (ca ? 3650L : 365L) * 86400000L), subject, key.getPublic());
    JcaX509ExtensionUtils extensions = new JcaX509ExtensionUtils();
    builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(ca));
    builder.addExtension(Extension.keyUsage, true, new KeyUsage(ca
        ? KeyUsage.keyCertSign | KeyUsage.cRLSign : KeyUsage.digitalSignature | KeyUsage.keyEncipherment));
    builder.addExtension(Extension.subjectKeyIdentifier, false, extensions.createSubjectKeyIdentifier(key.getPublic()));
    builder.addExtension(Extension.authorityKeyIdentifier, false, ca
        ? extensions.createAuthorityKeyIdentifier(key.getPublic()) : extensions.createAuthorityKeyIdentifier(root));
    if (!ca) {
      builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));
      builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(new GeneralName[] {
          new GeneralName(GeneralName.iPAddress, ip), new GeneralName(GeneralName.dNSName, "localhost") }));
    }
    PrivateKey signer = ca ? key.getPrivate() : (PrivateKey) authority.getKey("ca", password);
    return new JcaX509CertificateConverter().setProvider(provider).getCertificate(builder.build(
        new JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(signer)));
  }

  synchronized SSLContext forAddress(String ip) throws Exception {
    if (context != null && ip.equals(address) && leafExpiry.getTime() > System.currentTimeMillis() + 86400000L) return context;
    directory.mkdirs();
    if (authority == null) {
      File caFile = new File(directory, "authority.p12");
      if (caFile.exists()) {
        authority = load(caFile);
        root = (X509Certificate) authority.getCertificate("ca");
      } else {
        KeyPair pair = newKey();
        root = certificate(pair, null);
        authority = KeyStore.getInstance("PKCS12"); authority.load(null, password);
        authority.setKeyEntry("ca", pair.getPrivate(), password, new java.security.cert.Certificate[] { root });
        try { store(authority, caFile); }
        catch (Exception failure) { authority = null; root = null; throw failure; }
      }
    }
    File serverFile = new File(directory, "server.p12");
    KeyStore server = serverFile.exists() ? load(serverFile) : null;
    X509Certificate leaf = server == null ? null : (X509Certificate) server.getCertificate("server");
    boolean matches = false;
    if (leaf != null && leaf.getNotAfter().getTime() > System.currentTimeMillis() + 86400000L) {
      for (java.util.List<?> name : leaf.getSubjectAlternativeNames()) {
        if (Integer.valueOf(7).equals(name.get(0)) && ip.equals(name.get(1))) matches = true;
      }
    }
    if (!matches) {
      KeyPair pair = newKey(); leaf = certificate(pair, ip);
      server = KeyStore.getInstance("PKCS12"); server.load(null, password);
      server.setKeyEntry("server", pair.getPrivate(), password, new java.security.cert.Certificate[] { leaf, root });
      store(server, serverFile);
    }
    KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    managers.init(server, password);
    SSLContext next = SSLContext.getInstance("TLS"); next.init(managers.getKeyManagers(), null, random);
    address = ip; context = next; leafExpiry = leaf.getNotAfter();
    return context;
  }

  synchronized boolean needsRefresh(String ip) {
    return context == null || !ip.equals(address) || leafExpiry.getTime() <= System.currentTimeMillis() + 86400000L;
  }

  synchronized byte[] rootBytes() throws Exception { return root == null ? null : root.getEncoded(); }
  synchronized String expires() { return leafExpiry == null ? "" : leafExpiry.toString(); }
}
