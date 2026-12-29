package org.joinmastodon.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.ExternalShareActivity.ShareBoundary;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Regression tests for Fix 3 of the 1.3.5 audit (docs/AUDIT-1.3.5-TRIAGE.md
 * §Fix 3, R1 F4 + S1.1): EXTRA_STREAM is the primary multi-share channel and
 * ClipData the fallback, and only content: URIs cross the external boundary —
 * a file:// URI would crash the app's own content-URI media pipeline.
 *
 * <p>The scheme/precedence decisions are pure; the Uri-touching sanitize
 * wrapper is a thin filter over them.</p>
 */
public class ExternalShareBoundaryTest{

	@Test
	public void onlyContentSchemeCrossesTheBoundary(){
		assertTrue(ShareBoundary.acceptsScheme("content"));
		assertFalse(ShareBoundary.acceptsScheme("file"));
		assertFalse(ShareBoundary.acceptsScheme("http"));
		assertFalse(ShareBoundary.acceptsScheme("https"));
		assertFalse(ShareBoundary.acceptsScheme(null));
		assertFalse(ShareBoundary.acceptsScheme(""));
	}

	@Test
	public void extraStreamOnlyMultiShareKeepsItsAttachments(){
		// S1.1: a sender that populates ONLY EXTRA_STREAM (no ClipData)
		// must still deliver every attachment.
		List<String> stream=Arrays.asList("a", "b", "c");
		List<String> result=ShareBoundary.preferExtraStream(stream, null);
		assertSame(stream, result);
		assertEquals(3, result.size());
	}

	@Test
	public void extraStreamWinsOverClipDataWhenBothPresent(){
		List<String> stream=Arrays.asList("s1");
		List<String> clip=Arrays.asList("c1", "c2");
		assertSame(stream, ShareBoundary.preferExtraStream(stream, clip));
	}

	@Test
	public void clipDataIsTheFallbackNotAMerge(){
		// An empty EXTRA_STREAM (present but no items) still falls back.
		List<String> clip=Arrays.asList("c1", "c2");
		assertSame(clip, ShareBoundary.preferExtraStream(null, clip));
		assertSame(clip, ShareBoundary.preferExtraStream(Collections.emptyList(), clip));
	}

	@Test
	public void noChannelsMeansNoAttachments(){
		assertNull(ShareBoundary.preferExtraStream(null, null));
		List<String> empty=Collections.emptyList();
		assertSame(empty, ShareBoundary.preferExtraStream(null, empty));
	}

	@Test
	public void ownAuthoritiesAreRejectedAcrossBoundary(){
		String ownPkg="app.mammut.android";
		assertFalse(ShareBoundary.acceptsAuthority(ownPkg+".fileprovider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority(ownPkg+".self_update_provider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority(ownPkg, ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority(null, ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("", ownPkg));
		// User-ID prefixed authorities must be rejected (ContentResolver strips up to the last '@').
		assertFalse(ShareBoundary.acceptsAuthority("0@"+ownPkg+".fileprovider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("0@"+ownPkg+".self_update_provider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("10@"+ownPkg+".fileprovider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("0@"+ownPkg, ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("foo@bar@"+ownPkg+".fileprovider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("0@", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("@", ownPkg));
		// Mixed-case own authorities must also be rejected.
		assertFalse(ShareBoundary.acceptsAuthority("App.Mammut.Android.fileprovider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("APP.MAMMUT.ANDROID", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("0@App.Mammut.Android.fileprovider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority(ownPkg+".fileprovider", "APP.MAMMUT.ANDROID"));
		// Non-numeric or malformed '@' prefixes must be rejected.
		assertFalse(ShareBoundary.acceptsAuthority("foo@com.example.provider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("0@1@com.example.provider", ownPkg));
		assertFalse(ShareBoundary.acceptsAuthority("-1@com.example.provider", ownPkg));
		// Normal and cross-profile external authorities remain accepted.
		assertTrue(ShareBoundary.acceptsAuthority("com.android.providers.media.documents", ownPkg));
		assertTrue(ShareBoundary.acceptsAuthority("10@com.android.providers.media.documents", ownPkg));
		assertTrue(ShareBoundary.acceptsAuthority("0@com.google.android.apps.photos.contentprovider", ownPkg));
		assertTrue(ShareBoundary.acceptsAuthority("app.mammut.android.debug.other", "app.mammut.android.release"));
	}

	@Test
	public void stripUserIdRemovesEverythingThroughLastAt(){
		assertNull(ShareBoundary.stripUserId(null));
		assertEquals("", ShareBoundary.stripUserId(""));
		assertEquals("com.example.provider", ShareBoundary.stripUserId("com.example.provider"));
		assertEquals("app.mammut.android.fileprovider", ShareBoundary.stripUserId("0@app.mammut.android.fileprovider"));
		assertEquals("app.mammut.android.fileprovider", ShareBoundary.stripUserId("foo@bar@app.mammut.android.fileprovider"));
		assertEquals("", ShareBoundary.stripUserId("0@"));
	}
}
