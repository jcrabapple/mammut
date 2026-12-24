package org.joinmastodon.android.api;

import android.annotation.SuppressLint;
import android.os.Build;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.Certificate;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.internal.tls.OkHostnameVerifier;

/**
 * MAMMUT: Strictly scoped TLS helper for self-hosted Read-Later servers (Linkding, Karakeep,
 * Linkwarden, Wallabag, Custom Webhook).
 *
 * Keeps the app-wide {@code network_security_config.xml} and {@link MastodonAPIController}
 * untouched (Audit S1.4) while enabling:
 * <ul>
 *   <li>Opt-in trust of Android's user CA store ({@code AndroidCAStore}) for this client only.</li>
 *   <li>Cryptographic TOFU SHA-256 leaf certificate pinning bound strictly to {@code host:port}.</li>
 * </ul>
 */
public final class ReadLaterTlsHelper{
	private static final int INSPECT_TIMEOUT_MS=15_000;
	private static final char[] HEX_UPPER="0123456789ABCDEF".toCharArray();
	private static final DateTimeFormatter UTC_DATE_FMT=DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
			.withZone(ZoneOffset.UTC);

	private ReadLaterTlsHelper(){}

	/** Immutable snapshot of a server's presented leaf TLS certificate. */
	public static final class ServerCertInfo{
		public final String hostPort;
		public final String host;
		public final String subject;
		public final String issuer;
		public final String validFrom;
		public final String validUntil;
		public final boolean expiredOrNotYetValid;
		public final String sha256Fingerprint;
		public final boolean trustedBySystem;
		public final boolean hostnameMatches;

		public ServerCertInfo(
				String hostPort,
				String host,
				String subject,
				String issuer,
				String validFrom,
				String validUntil,
				boolean expiredOrNotYetValid,
				String sha256Fingerprint,
				boolean trustedBySystem,
				boolean hostnameMatches){
			this.hostPort=hostPort;
			this.host=host;
			this.subject=subject;
			this.issuer=issuer;
			this.validFrom=validFrom;
			this.validUntil=validUntil;
			this.expiredOrNotYetValid=expiredOrNotYetValid;
			this.sha256Fingerprint=sha256Fingerprint;
			this.trustedBySystem=trustedBySystem;
			this.hostnameMatches=hostnameMatches;
		}
	}

	/**
	 * Parse {@code url} and return canonical lowercase {@code host:port}
	 * (e.g. {@code linkding.lan:443}, {@code 192.168.1.10:9090}, {@code [::1]:8443}),
	 * or {@code ""} if invalid.
	 */
	public static String hostPortKey(@Nullable String url){
		if(url==null)
			return "";
		String trimmed=url.trim();
		if(trimmed.isEmpty())
			return "";
		HttpUrl parsed=HttpUrl.parse(trimmed);
		if(parsed!=null){
			return formatHostPort(parsed.host(), parsed.port());
		}
		try{
			URI uri=URI.create(trimmed);
			String scheme=uri.getScheme();
			String host=uri.getHost();
			if(scheme==null || host==null || host.isEmpty())
				return "";
			int port=uri.getPort();
			if(port<=0){
				if("https".equalsIgnoreCase(scheme))
					port=443;
				else if("http".equalsIgnoreCase(scheme))
					port=80;
				else
					return "";
			}
			return formatHostPort(host, port);
		}catch(Exception ignored){
			return "";
		}
	}

	/**
	 * Normalize a SHA-256 fingerprint string by stripping whitespace/colons, validating 64 hex
	 * characters, and returning uppercase colon-separated {@code AA:BB:CC:…} (32 bytes),
	 * or {@code ""} if invalid.
	 */
	public static String normalizeFingerprint(@Nullable String fp){
		if(fp==null)
			return "";
		StringBuilder hex=new StringBuilder(64);
		for(int i=0;i<fp.length();i++){
			char c=fp.charAt(i);
			if(c==':' || Character.isWhitespace(c))
				continue;
			if((c>='0' && c<='9') || (c>='a' && c<='f') || (c>='A' && c<='F')){
				hex.append(Character.toUpperCase(c));
			}else{
				return "";
			}
		}
		if(hex.length()!=64)
			return "";
		StringBuilder out=new StringBuilder(95);
		for(int i=0;i<64;i+=2){
			if(i>0)
				out.append(':');
			out.append(hex.charAt(i)).append(hex.charAt(i+1));
		}
		return out.toString();
	}

	/** Compute the uppercase colon-separated SHA-256 fingerprint of a DER-encoded certificate. */
	public static String sha256Fingerprint(@Nullable byte[] encodedCert){
		if(encodedCert==null || encodedCert.length==0)
			return "";
		try{
			byte[] digest=MessageDigest.getInstance("SHA-256").digest(encodedCert);
			StringBuilder sb=new StringBuilder(digest.length*3-1);
			for(int i=0;i<digest.length;i++){
				if(i>0)
					sb.append(':');
				int b=digest[i] & 0xFF;
				sb.append(HEX_UPPER[b>>>4]).append(HEX_UPPER[b & 0x0F]);
			}
			return sb.toString();
		}catch(NoSuchAlgorithmException e){
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}

	/** Return a concise preview like {@code AA:BB:CC:DD…EE:FF} for settings row subtitles. */
	public static String shortFingerprint(@Nullable String normalizedFp){
		String norm=normalizeFingerprint(normalizedFp);
		if(norm.isEmpty())
			return "";
		return norm.substring(0, 11)+"\u2026"+norm.substring(norm.length()-5);
	}

	/** Constant-time comparison of two SHA-256 fingerprints (returns {@code false} if either is invalid). */
	public static boolean matchesFingerprint(@Nullable String actual, @Nullable String expected){
		String a=normalizeFingerprint(actual);
		String b=normalizeFingerprint(expected);
		if(a.isEmpty() || b.isEmpty())
			return false;
		return MessageDigest.isEqual(
				a.getBytes(StandardCharsets.US_ASCII),
				b.getBytes(StandardCharsets.US_ASCII));
	}

	/**
	 * Walk the cause chain of {@code t} (with cycle protection) and return {@code true} if the
	 * failure stems from TLS certificate trust, handshake, or peer verification.
	 */
	public static boolean isCertificateException(@Nullable Throwable t){
		if(t==null)
			return false;
		Set<Throwable> visited=Collections.newSetFromMap(new IdentityHashMap<>());
		Throwable cur=t;
		while(cur!=null && visited.add(cur)){
			if(cur instanceof SSLHandshakeException
					|| cur instanceof SSLPeerUnverifiedException
					|| cur instanceof CertificateException
					|| cur instanceof CertPathValidatorException
					|| cur instanceof CertPathBuilderException){
				return true;
			}
			if(cur instanceof SSLException){
				String msg=cur.getMessage();
				if(msg!=null){
					String lower=msg.toLowerCase(Locale.ROOT);
					if(lower.contains("cert")
							|| lower.contains("trust")
							|| lower.contains("handshake")
							|| lower.contains("hostname")
							|| lower.contains("pkix")
							|| lower.contains("anchor")
							|| lower.contains("peer not authenticated")
							|| lower.contains("x509")
							|| lower.contains("chain")){
						return true;
					}
				}
			}
			cur=cur.getCause();
		}
		return false;
	}

	/**
	 * Connect directly over TLS to {@code serverUrl} solely to inspect its presented leaf
	 * certificate. Never transmits any HTTP headers, paths, or credentials.
	 */
	public static ServerCertInfo inspectServerCertificate(String serverUrl, boolean trustUserCerts) throws IOException{
		if(serverUrl==null || serverUrl.trim().isEmpty())
			throw new IOException("Server URL is empty.");
		HttpUrl parsed=HttpUrl.parse(serverUrl.trim());
		if(parsed==null || !parsed.isHttps() || parsed.host().isEmpty())
			throw new IOException("Enter a valid https:// URL.");
		if(!parsed.encodedUsername().isEmpty() || !parsed.encodedPassword().isEmpty())
			throw new IOException("Credentials in server URL are not allowed.");

		final String host=parsed.host();
		final int port=parsed.port();
		final String hostPort=formatHostPort(host, port);

		final X509Certificate[][] capturedChain=new X509Certificate[1][];
		final String[] capturedAuthType=new String[1];

		@SuppressLint("CustomX509TrustManager")
		X509TrustManager captureOnlyTm=new X509TrustManager(){
			@Override
			public void checkClientTrusted(X509Certificate[] chain, String authType){}

			@SuppressLint("TrustAllX509TrustManager")
			@Override
			public void checkServerTrusted(X509Certificate[] chain, String authType){
				capturedChain[0]=chain;
				capturedAuthType[0]=authType;
			}

			@Override
			public X509Certificate[] getAcceptedIssuers(){
				return new X509Certificate[0];
			}
		};

		SSLContext sslContext;
		try{
			sslContext=SSLContext.getInstance("TLS");
			sslContext.init(null, new TrustManager[]{captureOnlyTm}, null);
		}catch(GeneralSecurityException e){
			throw new IOException("Failed to initialize TLS inspection context.", e);
		}

		Socket rawSocket=new Socket();
		SSLSocket sslSocket=null;
		try{
			rawSocket.connect(new InetSocketAddress(host, port), INSPECT_TIMEOUT_MS);
			rawSocket.setSoTimeout(INSPECT_TIMEOUT_MS);
			sslSocket=(SSLSocket) sslContext.getSocketFactory().createSocket(rawSocket, host, port, true);
			sslSocket.setSoTimeout(INSPECT_TIMEOUT_MS);
			configureSni(sslSocket, host);
			sslSocket.startHandshake();

			SSLSession session=sslSocket.getSession();
			X509Certificate[] chain=capturedChain[0];
			if(chain==null || chain.length==0){
				Certificate[] peerCerts=session.getPeerCertificates();
				List<X509Certificate> x509List=new ArrayList<>();
				if(peerCerts!=null){
					for(Certificate c:peerCerts){
						if(c instanceof X509Certificate x)
							x509List.add(x);
					}
				}
				chain=x509List.toArray(new X509Certificate[0]);
			}
			if(chain.length==0)
				throw new IOException("Server did not present an X.509 certificate.");

			X509Certificate leaf=chain[0];
			String authType=capturedAuthType[0]!=null && !capturedAuthType[0].isEmpty()
					? capturedAuthType[0]
					: "RSA";
			boolean trusted=isChainTrusted(chain, authType, trustUserCerts);
			boolean hostnameMatches=OkHostnameVerifier.INSTANCE.verify(host, session);

			boolean expiredOrNotYetValid=false;
			try{
				leaf.checkValidity();
			}catch(CertificateExpiredException | CertificateNotYetValidException e){
				expiredOrNotYetValid=true;
			}

			String subject=leaf.getSubjectX500Principal()!=null ? leaf.getSubjectX500Principal().getName() : "";
			String issuer=leaf.getIssuerX500Principal()!=null ? leaf.getIssuerX500Principal().getName() : "";
			String validFrom=leaf.getNotBefore()!=null ? UTC_DATE_FMT.format(leaf.getNotBefore().toInstant()) : "";
			String validUntil=leaf.getNotAfter()!=null ? UTC_DATE_FMT.format(leaf.getNotAfter().toInstant()) : "";
			String sha256;
			try{
				sha256=sha256Fingerprint(leaf.getEncoded());
			}catch(CertificateEncodingException e){
				throw new IOException("Failed to encode server certificate.", e);
			}
			if(sha256.isEmpty())
				throw new IOException("Failed to compute certificate fingerprint.");

			return new ServerCertInfo(
					hostPort,
					host,
					subject,
					issuer,
					validFrom,
					validUntil,
					expiredOrNotYetValid,
					sha256,
					trusted,
					hostnameMatches);
		}finally{
			if(sslSocket!=null){
				try{
					sslSocket.close();
				}catch(IOException ignored){
				}
			}else{
				try{
					rawSocket.close();
				}catch(IOException ignored){
				}
			}
		}
	}

	/**
	 * Build a scoped {@link X509TrustManager} that tries:
	 * <ol>
	 *   <li>{@code systemTrustManager}</li>
	 *   <li>{@code userTrustManager} (when non-null)</li>
	 *   <li>Exact SHA-256 leaf fingerprint match against {@code expectedSha256} (when valid)</li>
	 * </ol>
	 * and throws the original {@link CertificateException} otherwise.
	 */
	@SuppressLint("CustomX509TrustManager")
	public static X509TrustManager createScopedTrustManager(
			@NonNull X509TrustManager systemTrustManager,
			@Nullable X509TrustManager userTrustManager,
			@Nullable String expectedSha256){
		if(systemTrustManager==null)
			throw new IllegalArgumentException("systemTrustManager must not be null");
		final String normalizedPin=normalizeFingerprint(expectedSha256);

		return new X509TrustManager(){
			@Override
			public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException{
				systemTrustManager.checkClientTrusted(chain, authType);
			}

			@Override
			public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException{
				CertificateException systemError;
				try{
					systemTrustManager.checkServerTrusted(chain, authType);
					return;
				}catch(CertificateException e){
					systemError=e;
				}

				if(userTrustManager!=null){
					try{
						userTrustManager.checkServerTrusted(chain, authType);
						return;
					}catch(CertificateException ignored){
					}
				}

				if(!normalizedPin.isEmpty() && chain!=null && chain.length>0 && chain[0]!=null){
					try{
						String actual=sha256Fingerprint(chain[0].getEncoded());
						if(matchesFingerprint(actual, normalizedPin))
							return;
					}catch(CertificateEncodingException ignored){
					}
				}

				throw systemError;
			}

			@Override
			public X509Certificate[] getAcceptedIssuers(){
				X509Certificate[] sys=systemTrustManager.getAcceptedIssuers();
				if(userTrustManager==null)
					return sys!=null ? sys : new X509Certificate[0];
				X509Certificate[] usr=userTrustManager.getAcceptedIssuers();
				if(sys==null || sys.length==0)
					return usr!=null ? usr : new X509Certificate[0];
				if(usr==null || usr.length==0)
					return sys;
				X509Certificate[] combined=Arrays.copyOf(sys, sys.length+usr.length);
				System.arraycopy(usr, 0, combined, sys.length, usr.length);
				return combined;
			}
		};
	}

	/**
	 * Build a scoped {@link HostnameVerifier} that delegates to {@code defaultVerifier} first,
	 * and otherwise accepts ONLY if BOTH the peer's {@code host:port} matches {@code pinnedHostPort}
	 * AND the peer's leaf certificate SHA-256 matches {@code expectedSha256}.
	 */
	public static HostnameVerifier createScopedHostnameVerifier(
			@NonNull HostnameVerifier defaultVerifier,
			@Nullable String pinnedHostPort,
			@Nullable String expectedSha256){
		if(defaultVerifier==null)
			throw new IllegalArgumentException("defaultVerifier must not be null");
		final String normalizedPinnedHost=normalizeHostPort(pinnedHostPort);
		final String normalizedPin=normalizeFingerprint(expectedSha256);

		return (hostname, session)->{
			if(defaultVerifier.verify(hostname, session))
				return true;
			if(normalizedPinnedHost.isEmpty() || normalizedPin.isEmpty() || session==null)
				return false;
			int peerPort=session.getPeerPort();
			if(peerPort<=0)
				peerPort=443;
			String actualHostPort=formatHostPort(hostname, peerPort);
			if(!actualHostPort.equalsIgnoreCase(normalizedPinnedHost))
				return false;
			Certificate[] peerCerts;
			try{
				peerCerts=session.getPeerCertificates();
			}catch(SSLPeerUnverifiedException e){
				return false;
			}
			if(peerCerts==null || peerCerts.length==0 || !(peerCerts[0] instanceof X509Certificate leaf))
				return false;
			try{
				String actualFp=sha256Fingerprint(leaf.getEncoded());
				return matchesFingerprint(actualFp, normalizedPin);
			}catch(CertificateEncodingException e){
				return false;
			}
		};
	}

	/**
	 * Load an {@link X509TrustManager} backed by Android's {@code AndroidCAStore} (system +
	 * user-installed CAs). Returns {@code null} gracefully when unavailable (e.g. desktop JVM tests).
	 */
	@Nullable
	public static X509TrustManager loadAndroidUserTrustManager(){
		try{
			KeyStore ks=KeyStore.getInstance("AndroidCAStore");
			ks.load(null, null);
			return firstX509TrustManager(ks);
		}catch(Exception ignored){
			return null;
		}
	}

	/** Load the platform's default system {@link X509TrustManager}. */
	@Nullable
	public static X509TrustManager loadSystemTrustManager(){
		try{
			return firstX509TrustManager(null);
		}catch(Exception ignored){
			return null;
		}
	}

	/**
	 * Return {@code baseClient} unchanged when neither user-CA trust nor a matching host:port pin
	 * applies to {@code targetUrl}; otherwise clone {@code baseClient} with the scoped TLS config.
	 */
	public static OkHttpClient buildClient(
			@NonNull OkHttpClient baseClient,
			boolean trustUserCerts,
			@Nullable String targetUrl,
			@Nullable String pinnedHostPort,
			@Nullable String pinnedSha256){
		String targetHostPort=hostPortKey(targetUrl);
		String normalizedPinnedHost=normalizeHostPort(pinnedHostPort);
		String normalizedPin=normalizeFingerprint(pinnedSha256);
		boolean pinApplies=!normalizedPinnedHost.isEmpty()
				&& !normalizedPin.isEmpty()
				&& !targetHostPort.isEmpty()
				&& normalizedPinnedHost.equalsIgnoreCase(targetHostPort);

		if(!trustUserCerts && !pinApplies)
			return baseClient;

		X509TrustManager systemTm=loadSystemTrustManager();
		if(systemTm==null)
			return baseClient;

		X509TrustManager userTm=trustUserCerts ? loadAndroidUserTrustManager() : null;
		if(userTm==null && !pinApplies)
			return baseClient;

		X509TrustManager scopedTm=createScopedTrustManager(systemTm, userTm, pinApplies ? normalizedPin : null);
		SSLContext sslContext;
		try{
			sslContext=SSLContext.getInstance("TLS");
			sslContext.init(null, new TrustManager[]{scopedTm}, null);
		}catch(GeneralSecurityException e){
			return baseClient;
		}

		OkHttpClient.Builder builder=baseClient.newBuilder()
				.sslSocketFactory(sslContext.getSocketFactory(), scopedTm);
		if(pinApplies){
			builder.hostnameVerifier(createScopedHostnameVerifier(
					OkHostnameVerifier.INSTANCE,
					normalizedPinnedHost,
					normalizedPin));
			// Prevent cross-host redirects from reusing the pinned-certificate client.
			builder.addNetworkInterceptor(chain->{
				String actualHostPort=hostPortKey(chain.request().url().toString());
				if(!normalizedPinnedHost.equalsIgnoreCase(actualHostPort)){
					throw new SSLPeerUnverifiedException(
							"Pinned certificate for "+normalizedPinnedHost+" cannot be used for "+actualHostPort);
				}
				return chain.proceed(chain.request());
			});
		}
		return builder.build();
	}

	@Nullable
	private static X509TrustManager firstX509TrustManager(@Nullable KeyStore keyStore) throws GeneralSecurityException{
		TrustManagerFactory tmf=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		tmf.init(keyStore);
		for(TrustManager tm:tmf.getTrustManagers()){
			if(tm instanceof X509TrustManager x509)
				return x509;
		}
		return null;
	}

	private static boolean isChainTrusted(X509Certificate[] chain, String authType, boolean trustUserCerts){
		X509TrustManager sysTm=loadSystemTrustManager();
		if(sysTm!=null){
			try{
				sysTm.checkServerTrusted(chain, authType);
				return true;
			}catch(CertificateException ignored){
			}
		}
		if(trustUserCerts){
			X509TrustManager userTm=loadAndroidUserTrustManager();
			if(userTm!=null){
				try{
					userTm.checkServerTrusted(chain, authType);
					return true;
				}catch(CertificateException ignored){
				}
			}
		}
		return false;
	}

	@SuppressLint("NewApi")
	private static void configureSni(SSLSocket sslSocket, String host){
		if(isIpLiteral(host))
			return;
		if(Build.VERSION.SDK_INT!=0 && Build.VERSION.SDK_INT<Build.VERSION_CODES.N)
			return;
		try{
			SSLParameters params=sslSocket.getSSLParameters();
			params.setServerNames(Collections.singletonList(new SNIHostName(host)));
			sslSocket.setSSLParameters(params);
		}catch(LinkageError | IllegalArgumentException | UnsupportedOperationException ignored){
		}
	}

	private static boolean isIpLiteral(String host){
		if(host==null || host.isEmpty())
			return true;
		if(host.indexOf(':')>=0)
			return true;
		// IPv4 literal check (digits and dots only)
		boolean hasDot=false;
		for(int i=0;i<host.length();i++){
			char c=host.charAt(i);
			if(c=='.'){
				hasDot=true;
			}else if(c<'0' || c>'9'){
				return false;
			}
		}
		return hasDot;
	}

	static String formatHostPort(@Nullable String host, int port){
		if(host==null || port<=0 || port>65535)
			return "";
		String h=host.trim().toLowerCase(Locale.ROOT);
		if(h.startsWith("[") && h.endsWith("]") && h.length()>2)
			h=h.substring(1, h.length()-1);
		if(h.isEmpty())
			return "";
		if(h.indexOf(':')>=0){
			HttpUrl canonical=HttpUrl.parse("https://["+h+"]:"+port+"/");
			if(canonical!=null && !canonical.host().isEmpty())
				h=canonical.host().toLowerCase(Locale.ROOT);
			return "["+h+"]:"+port;
		}
		return h+":"+port;
	}

	private static String normalizeHostPort(@Nullable String hostPort){
		if(hostPort==null)
			return "";
		String trimmed=hostPort.trim();
		if(trimmed.isEmpty())
			return "";
		if(trimmed.contains("://"))
			return hostPortKey(trimmed);
		return hostPortKey("https://"+trimmed);
	}
}
