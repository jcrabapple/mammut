package org.joinmastodon.android.ui.utils;

import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MultiAccountPolicyTest {

	@Test
	public void sameInstanceDifferentAccountIdsMatch() {
		assertTrue(UiUtils.MultiAccountPolicy.isSameInstanceAccount("dmv.community_109234", "dmv.community_998877"));
	}

	@Test
	public void sameInstanceIsCaseInsensitive() {
		assertTrue(UiUtils.MultiAccountPolicy.isSameInstanceAccount("DMV.Community_1", "dmv.community_2"));
	}

	@Test
	public void domainPrefixDoesNotFalseMatchDifferentInstance() {
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("social.example_1", "social.example.org_2"));
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("social.example.org_1", "social.example_2"));
	}

	@Test
	public void differentInstancesDoNotMatch() {
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("mastodon.social_1", "hachyderm.io_1"));
	}

	@Test
	public void malformedOrNullAccountIdsDoNotThrow() {
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount(null, "mastodon.social_1"));
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("mastodon.social_1", null));
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("nounderscore", "nounderscore"));
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("_123", "_456"));
	}

	@Test
	public void canOpenStatusInAccountRequiresMultipleAccounts() {
		Status status = statusWithUrl("https://mastodon.social/@alice/123");
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(0, status));
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(1, status));
		assertTrue(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, status));
	}

	@Test
	public void canOpenStatusInAccountRejectsNullPreviewAndMissingUrl() {
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, null));

		Status preview = statusWithUrl("https://mastodon.social/@alice/123");
		preview.preview = true;
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, preview));

		Status nullUrl = statusWithUrl(null);
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, nullUrl));

		Status emptyUrl = statusWithUrl("");
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, emptyUrl));

		Status blankUrl = statusWithUrl("   ");
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, blankUrl));
	}

	@Test
	public void canOpenStatusInAccountUsesContentStatusForReblogs() {
		Status outer = statusWithUrl(null);
		outer.reblog = statusWithUrl("https://hachyderm.io/@bob/456");
		assertTrue(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, outer));

		Status reblogMissingUrl = statusWithUrl("https://mastodon.social/@alice/reblog");
		reblogMissingUrl.reblog = statusWithUrl("");
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, reblogMissingUrl));

		Status reblogPreview = statusWithUrl(null);
		reblogPreview.reblog = statusWithUrl("https://hachyderm.io/@bob/789");
		reblogPreview.reblog.preview = true;
		assertFalse(UiUtils.MultiAccountPolicy.canOpenStatusInAccount(2, reblogPreview));
	}

	@Test
	public void postMenuIncludesOpenWithAccountAfterOpenInBrowser() throws IOException {
		String xml = readResource("src/main/res/menu/post.xml");
		int openInBrowserIdx = xml.indexOf("android:id=\"@+id/open_in_browser\"");
		int openWithAccountIdx = xml.indexOf("android:id=\"@+id/open_with_account\"");
		assertTrue("Expected open_in_browser in post.xml", openInBrowserIdx >= 0);
		assertTrue("Expected open_with_account in post.xml", openWithAccountIdx > openInBrowserIdx);
		assertTrue(xml.contains("android:title=\"@string/sk_open_with_account\""));
	}

	private static Status statusWithUrl(String url) {
		Status status = new Status();
		status.url = url;
		return status;
	}

	private static String readResource(String relative) throws IOException {
		Path direct = Paths.get(relative);
		Path resolved = Files.exists(direct) ? direct : Paths.get("mastodon", relative);
		return new String(Files.readAllBytes(resolved), StandardCharsets.UTF_8);
	}
}
