package org.joinmastodon.android.api;

import org.junit.Test;

import java.io.IOException;
import java.math.BigInteger;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.security.PublicKey;
import java.security.cert.CertPathValidatorException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.Set;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.X509TrustManager;

import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ReadLaterTlsHelperTest{

	@Test
	public void hostPortKeyCanonicalizesUrlsAndRejectsInvalid(){
		assertEquals("linkding.lan:443",
				ReadLaterTlsHelper.hostPortKey("https://Linkding.LAN/api/bookmarks/"));
		assertEquals("linkding.lan:443",
				ReadLaterTlsHelper.hostPortKey("https://LINKDING.LAN:443/"));
		assertEquals("192.168.1.10:9090",
				ReadLaterTlsHelper.hostPortKey("https://192.168.1.10:9090/api/v1/bookmarks"));
		assertEquals("[::1]:8443",
				ReadLaterTlsHelper.hostPortKey("https://[::1]:8443/api"));
		assertEquals("[::1]:8443",
				ReadLaterTlsHelper.hostPortKey("https://[0:0:0:0:0:0:0:1]:8443/api"));
		assertEquals("[::1]:443",
				ReadLaterTlsHelper.hostPortKey("https://[::1]/"));

		assertEquals("", ReadLaterTlsHelper.hostPortKey(null));
		assertEquals("", ReadLaterTlsHelper.hostPortKey(""));
		assertEquals("", ReadLaterTlsHelper.hostPortKey("   "));
		assertEquals("", ReadLaterTlsHelper.hostPortKey("not a url"));
		assertEquals("", ReadLaterTlsHelper.hostPortKey("ftp://example.com/file"));
		assertEquals("", ReadLaterTlsHelper.hostPortKey("https://"));
	}

	@Test
	public void fingerprintNormalizationSha256ShortAndConstantTimeMatching(){
		byte[] sample="test-cert-der-bytes".getBytes(StandardCharsets.UTF_8);
		String fp=ReadLaterTlsHelper.sha256Fingerprint(sample);
		assertEquals(95, fp.length());
		assertEquals(fp, ReadLaterTlsHelper.normalizeFingerprint(fp));

		String compactLower=fp.replace(":", "").toLowerCase();
		assertEquals(fp, ReadLaterTlsHelper.normalizeFingerprint("  "+compactLower+" \n "));
		assertTrue(ReadLaterTlsHelper.matchesFingerprint(fp, compactLower));

		// Flip one hex character -> must not match
		String altered=(fp.charAt(0)=='A' ? "B" : "A")+fp.substring(1);
		assertFalse(ReadLaterTlsHelper.matchesFingerprint(fp, altered));

		// Short preview format: AA:BB:CC:DD…EE:FF
		String preview=ReadLaterTlsHelper.shortFingerprint(compactLower);
		assertEquals(fp.substring(0, 11)+"\u2026"+fp.substring(fp.length()-5), preview);

		// Malformed fingerprints rejected
		assertEquals("", ReadLaterTlsHelper.normalizeFingerprint(null));
		assertEquals("", ReadLaterTlsHelper.normalizeFingerprint(""));
		assertEquals("", ReadLaterTlsHelper.normalizeFingerprint("AA:BB:CC"));
		assertEquals("", ReadLaterTlsHelper.normalizeFingerprint(compactLower+"00"));
		assertEquals("", ReadLaterTlsHelper.normalizeFingerprint(compactLower.substring(0, 63)+"Z"));
		assertEquals("", ReadLaterTlsHelper.shortFingerprint("invalid"));
		assertFalse(ReadLaterTlsHelper.matchesFingerprint(fp, "invalid"));
		assertFalse(ReadLaterTlsHelper.matchesFingerprint("", ""));
	}

	@Test
	public void scopedTrustManagerEnforcesSystemUserAndPinnedFallbackOrder() throws Exception{
		X509Certificate certA=new StubX509Certificate("cert-A".getBytes(StandardCharsets.UTF_8));
		X509Certificate certB=new StubX509Certificate("cert-B".getBytes(StandardCharsets.UTF_8));
		String fpA=ReadLaterTlsHelper.sha256Fingerprint(certA.getEncoded());
		X509Certificate[] chainA=new X509Certificate[]{certA};
		X509Certificate[] chainB=new X509Certificate[]{certB};

		X509TrustManager acceptAll=new StubTrustManager(true);
		X509TrustManager rejectAll=new StubTrustManager(false);

		// 1. Passes when system trust manager accepts (even with no user TM or pin)
		X509TrustManager sysAccepts=ReadLaterTlsHelper.createScopedTrustManager(acceptAll, null, null);
		sysAccepts.checkServerTrusted(chainA, "RSA");

		// 2. Passes when system rejects, user trust manager accepts
		X509TrustManager userAccepts=ReadLaterTlsHelper.createScopedTrustManager(rejectAll, acceptAll, null);
		userAccepts.checkServerTrusted(chainA, "RSA");

		// 3. Passes when both reject, leaf cert SHA-256 matches pinned fingerprint
		X509TrustManager pinMatches=ReadLaterTlsHelper.createScopedTrustManager(
				rejectAll, rejectAll, fpA.replace(":", "").toLowerCase());
		pinMatches.checkServerTrusted(chainA, "RSA");

		// 4. Throws CertificateException when leaf cert SHA-256 does NOT match pinned fingerprint
		try{
			pinMatches.checkServerTrusted(chainB, "RSA");
			fail("Expected CertificateException for non-matching leaf certificate");
		}catch(CertificateException expected){
			// expected
		}

		// 5. Throws CertificateException when no pin and no user trust manager
		X509TrustManager strictReject=ReadLaterTlsHelper.createScopedTrustManager(rejectAll, null, null);
		try{
			strictReject.checkServerTrusted(chainA, "RSA");
			fail("Expected CertificateException when rejected by system TM with no user TM or pin");
		}catch(CertificateException expected){
			// expected
		}

		// 6. Throws CertificateException when chain is empty even if pin is set
		try{
			pinMatches.checkServerTrusted(new X509Certificate[0], "RSA");
			fail("Expected CertificateException for empty chain");
		}catch(CertificateException expected){
			// expected
		}
	}

	@Test
	public void scopedHostnameVerifierEnforcesExactHostPortAndPinBinding() throws Exception{
		X509Certificate certA=new StubX509Certificate("pinned-leaf-A".getBytes(StandardCharsets.UTF_8));
		X509Certificate certB=new StubX509Certificate("other-leaf-B".getBytes(StandardCharsets.UTF_8));
		String fpA=ReadLaterTlsHelper.sha256Fingerprint(certA.getEncoded());

		HostnameVerifier alwaysPass=(h, s)->true;
		HostnameVerifier alwaysFail=(h, s)->false;

		// 1. Passes when default verifier accepts
		HostnameVerifier vPass=ReadLaterTlsHelper.createScopedHostnameVerifier(alwaysPass, "linkding.lan:443", fpA);
		assertTrue(vPass.verify("other.example", new StubSSLSession(443, new Certificate[]{certB})));

		// 2. Passes when default rejects, host:port matches pin, AND peer cert SHA-256 matches pin
		HostnameVerifier vPin=ReadLaterTlsHelper.createScopedHostnameVerifier(alwaysFail, "Linkding.LAN:443", fpA);
		assertTrue(vPin.verify("linkding.lan", new StubSSLSession(443, new Certificate[]{certA})));
		// peerPort <= 0 falls back to 443
		assertTrue(vPin.verify("linkding.lan", new StubSSLSession(-1, new Certificate[]{certA})));

		// 3. Rejects when host matches but port differs!
		assertFalse(vPin.verify("linkding.lan", new StubSSLSession(8443, new Certificate[]{certA})));

		// 4. Rejects when host:port matches but peer cert SHA-256 differs!
		assertFalse(vPin.verify("linkding.lan", new StubSSLSession(443, new Certificate[]{certB})));

		// 5. Rejects when host differs even if cert SHA-256 matches!
		assertFalse(vPin.verify("evil.lan", new StubSSLSession(443, new Certificate[]{certA})));

		// 6. IPv6 host:port binding works with bracketed or unbracketed hostname
		HostnameVerifier vIpv6=ReadLaterTlsHelper.createScopedHostnameVerifier(alwaysFail, "[::1]:8443", fpA);
		assertTrue(vIpv6.verify("::1", new StubSSLSession(8443, new Certificate[]{certA})));
		assertTrue(vIpv6.verify("[::1]", new StubSSLSession(8443, new Certificate[]{certA})));
		assertFalse(vIpv6.verify("::1", new StubSSLSession(443, new Certificate[]{certA})));

		// 7. Rejects when peer certificates cannot be read
		assertFalse(vPin.verify("linkding.lan", new StubSSLSession(443, null)));
	}

	@Test
	public void isCertificateExceptionDetectsTlsFailuresAndIgnoresNonTlsErrors(){
		assertTrue(ReadLaterTlsHelper.isCertificateException(new SSLHandshakeException("Trust anchor not found")));
		assertTrue(ReadLaterTlsHelper.isCertificateException(new SSLPeerUnverifiedException("Hostname mismatch")));
		assertTrue(ReadLaterTlsHelper.isCertificateException(new CertificateException("Untrusted cert")));
		assertTrue(ReadLaterTlsHelper.isCertificateException(new CertPathValidatorException("Path validation failed")));

		// Nested / wrapped exception chain
		Throwable nested=new IOException("request failed",
				new RuntimeException("tls", new CertPathValidatorException("no trust anchor")));
		assertTrue(ReadLaterTlsHelper.isCertificateException(nested));

		// SSLException with cert/handshake message vs generic transport reset
		assertTrue(ReadLaterTlsHelper.isCertificateException(new SSLException("PKIX path building failed")));
		assertFalse(ReadLaterTlsHelper.isCertificateException(new SSLException("Connection reset by peer")));

		// Non-TLS errors
		assertFalse(ReadLaterTlsHelper.isCertificateException(null));
		assertFalse(ReadLaterTlsHelper.isCertificateException(new IOException("broken pipe")));
		assertFalse(ReadLaterTlsHelper.isCertificateException(new SocketTimeoutException("timeout")));
		assertFalse(ReadLaterTlsHelper.isCertificateException(new UnknownHostException("nxdomain")));

		// Cycle guard (must terminate without StackOverflowError)
		RuntimeException cycleA=new RuntimeException("a");
		RuntimeException cycleB=new RuntimeException("b", cycleA);
		cycleA.initCause(cycleB);
		assertFalse(ReadLaterTlsHelper.isCertificateException(cycleA));
	}

	@Test
	public void buildClientReturnsBaseUnchangedWhenNoOverrideAppliesAndClonesWhenPinMatches() throws Exception{
		OkHttpClient base=new OkHttpClient();
		X509Certificate cert=new StubX509Certificate("pin-build-test".getBytes(StandardCharsets.UTF_8));
		String fp=ReadLaterTlsHelper.sha256Fingerprint(cert.getEncoded());

		// No user certs, no pin -> exact base instance
		assertSame(base, ReadLaterTlsHelper.buildClient(base, false, "https://linkding.lan/api/bookmarks/", "", ""));

		// Pin for a DIFFERENT host -> exact base instance
		assertSame(base, ReadLaterTlsHelper.buildClient(base, false, "https://linkding.lan/api/bookmarks/", "other.lan:443", fp));

		// Pin for a DIFFERENT port -> exact base instance
		assertSame(base, ReadLaterTlsHelper.buildClient(base, false, "https://linkding.lan:8443/api/bookmarks/", "linkding.lan:443", fp));

		// Pin for the EXACT host:port -> cloned scoped client with custom verifier and network interceptor
		OkHttpClient scoped=ReadLaterTlsHelper.buildClient(base, false, "https://linkding.lan/api/bookmarks/", "linkding.lan:443", fp);
		assertNotSame(base, scoped);
		assertNotSame(base.hostnameVerifier(), scoped.hostnameVerifier());
		assertEquals(base.networkInterceptors().size()+1, scoped.networkInterceptors().size());
	}

	private static final class StubTrustManager implements X509TrustManager{
		private final boolean accept;

		StubTrustManager(boolean accept){
			this.accept=accept;
		}

		@Override
		public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException{
			if(!accept)
				throw new CertificateException("rejected client");
		}

		@Override
		public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException{
			if(!accept)
				throw new CertificateException("rejected server");
		}

		@Override
		public X509Certificate[] getAcceptedIssuers(){
			return new X509Certificate[0];
		}
	}

	private static final class StubX509Certificate extends X509Certificate{
		private final byte[] encoded;

		StubX509Certificate(byte[] encoded){
			this.encoded=encoded;
		}

		@Override public byte[] getEncoded(){ return encoded; }
		@Override public void checkValidity(){}
		@Override public void checkValidity(Date date){}
		@Override public int getVersion(){ return 3; }
		@Override public BigInteger getSerialNumber(){ return BigInteger.ONE; }
		@Override public Principal getIssuerDN(){ return ()->"CN=Test"; }
		@Override public Principal getSubjectDN(){ return ()->"CN=Test"; }
		@Override public Date getNotBefore(){ return new Date(0); }
		@Override public Date getNotAfter(){ return new Date(Long.MAX_VALUE); }
		@Override public byte[] getTBSCertificate(){ return encoded; }
		@Override public byte[] getSignature(){ return new byte[0]; }
		@Override public String getSigAlgName(){ return "SHA256withRSA"; }
		@Override public String getSigAlgOID(){ return "1.2.840.113549.1.1.11"; }
		@Override public byte[] getSigAlgParams(){ return null; }
		@Override public boolean[] getIssuerUniqueID(){ return null; }
		@Override public boolean[] getSubjectUniqueID(){ return null; }
		@Override public boolean[] getKeyUsage(){ return null; }
		@Override public int getBasicConstraints(){ return -1; }
		@Override public void verify(PublicKey key){}
		@Override public void verify(PublicKey key, String sigProvider){}
		@Override public String toString(){ return "StubX509Certificate"; }
		@Override public PublicKey getPublicKey(){ return null; }
		@Override public boolean hasUnsupportedCriticalExtension(){ return false; }
		@Override public Set<String> getCriticalExtensionOIDs(){ return Collections.emptySet(); }
		@Override public Set<String> getNonCriticalExtensionOIDs(){ return Collections.emptySet(); }
		@Override public byte[] getExtensionValue(String oid){ return null; }
	}

	private static final class StubSSLSession implements SSLSession{
		private final int peerPort;
		private final Certificate[] peerCerts;

		StubSSLSession(int peerPort, Certificate[] peerCerts){
			this.peerPort=peerPort;
			this.peerCerts=peerCerts;
		}

		@Override public Certificate[] getPeerCertificates() throws SSLPeerUnverifiedException{
			if(peerCerts==null)
				throw new SSLPeerUnverifiedException("no peer certs");
			return peerCerts;
		}

		@Override public int getPeerPort(){ return peerPort; }
		@Override public byte[] getId(){ return new byte[0]; }
		@Override public SSLSessionContext getSessionContext(){ return null; }
		@Override public long getCreationTime(){ return 0; }
		@Override public long getLastAccessedTime(){ return 0; }
		@Override public void invalidate(){}
		@Override public boolean isValid(){ return true; }
		@Override public void putValue(String name, Object value){}
		@Override public Object getValue(String name){ return null; }
		@Override public void removeValue(String name){}
		@Override public String[] getValueNames(){ return new String[0]; }
		@Override public Certificate[] getLocalCertificates(){ return new Certificate[0]; }
		@SuppressWarnings("removal")
		@Override public javax.security.cert.X509Certificate[] getPeerCertificateChain(){ return new javax.security.cert.X509Certificate[0]; }
		@Override public Principal getPeerPrincipal(){ return ()->"CN=Test"; }
		@Override public Principal getLocalPrincipal(){ return null; }
		@Override public String getCipherSuite(){ return "TLS_AES_128_GCM_SHA256"; }
		@Override public String getProtocol(){ return "TLSv1.3"; }
		@Override public String getPeerHost(){ return "linkding.lan"; }
		@Override public int getPacketBufferSize(){ return 0; }
		@Override public int getApplicationBufferSize(){ return 0; }
	}
}
