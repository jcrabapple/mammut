package org.joinmastodon.android.fragments;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.api.requests.announcements.DismissAnnouncement;
import org.joinmastodon.android.model.Announcement;
import org.joinmastodon.android.model.InstanceV1;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.displayitems.AnnouncementHeaderStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.HeaderStatusDisplayItem;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AnnouncementsTest{

	@Test
	public void dismissAnnouncementUsesPostEndpointAndBody() throws Exception{
		assertEquals(MastodonAPIRequest.class, DismissAnnouncement.class.getSuperclass());
		assertNotNull(DismissAnnouncement.class.getConstructor(String.class));
		assertEquals("/announcements/ann-42/dismiss", DismissAnnouncement.buildPath("ann-42"));

		String source=readRes("src/main/java/org/joinmastodon/android/api/requests/announcements/DismissAnnouncement.java");
		assertTrue(source.contains("HttpMethod.POST"));
		assertTrue(source.contains("setRequestBody(new Object())"));
	}

	@Test
	public void announcementToStatusMapsFields(){
		Announcement a=new Announcement();
		a.id="101";
		a.content="<p>Maintenance tonight</p>";
		a.publishedAt=Instant.parse("2026-12-30T10:00:00Z");
		a.startsAt=Instant.parse("2026-12-31T02:00:00Z");
		a.updatedAt=Instant.parse("2026-12-30T12:00:00Z");

		Status status=a.toStatus();
		assertEquals("101", status.id);
		assertEquals("<p>Maintenance tonight</p>", status.content);
		assertEquals(a.startsAt, status.createdAt);
		assertEquals(a.updatedAt, status.editedAt);
	}

	@Test
	public void sortAnnouncementsPlacesUnreadBeforeReadPreservingOrder(){
		Announcement readOld=announcement("1", true);
		Announcement unreadFirst=announcement("2", false);
		Announcement readNew=announcement("3", true);
		Announcement unreadSecond=announcement("4", false);

		List<Announcement> sorted=AnnouncementsFragment.sortAnnouncementsUnreadFirst(
				Arrays.asList(readOld, unreadFirst, readNew, unreadSecond));

		assertEquals(4, sorted.size());
		assertEquals("2", sorted.get(0).id);
		assertEquals("4", sorted.get(1).id);
		assertEquals("1", sorted.get(2).id);
		assertEquals("3", sorted.get(3).id);
	}

	@Test
	public void unreadTrackingSignalsCompletionOnlyWhenLastUnreadDismissed(){
		List<Announcement> list=Arrays.asList(
				announcement("a1", false),
				announcement("a2", false),
				announcement("a3", true));
		List<String> unread=AnnouncementsFragment.collectUnreadIds(list);
		assertEquals(Arrays.asList("a1", "a2"), unread);

		assertFalse(AnnouncementsFragment.removeUnreadId(unread, "a1"));
		assertEquals(Collections.singletonList("a2"), unread);

		assertTrue(AnnouncementsFragment.removeUnreadId(unread, "a2"));
		assertTrue(unread.isEmpty());
	}

	@Test
	public void headerHelpersHandleFallbacksAndDoNotInheritPostHeader(){
		assertFalse(HeaderStatusDisplayItem.class.isAssignableFrom(AnnouncementHeaderStatusDisplayItem.class));

		InstanceV1 inst=new InstanceV1();
		inst.title="Mastodon Social";
		inst.thumbnail="https://mastodon.social/thumb.png";
		assertEquals("Mastodon Social", AnnouncementHeaderStatusDisplayItem.resolveInstanceTitle(inst, "mastodon.social"));
		assertEquals("https://mastodon.social/thumb.png", AnnouncementHeaderStatusDisplayItem.resolveAvatarUrl(inst));

		inst.title="";
		inst.thumbnail="";
		assertEquals("mastodon.social", AnnouncementHeaderStatusDisplayItem.resolveInstanceTitle(inst, "mastodon.social"));
		assertNull(AnnouncementHeaderStatusDisplayItem.resolveAvatarUrl(inst));
		assertEquals("fallback.social", AnnouncementHeaderStatusDisplayItem.resolveInstanceTitle(null, "fallback.social"));
		assertNull(AnnouncementHeaderStatusDisplayItem.resolveAvatarUrl(null));

		Announcement a=new Announcement();
		Instant published=Instant.parse("2026-12-20T08:00:00Z");
		Instant starts=Instant.parse("2026-12-21T08:00:00Z");
		Instant updated=Instant.parse("2026-12-22T08:00:00Z");
		a.updatedAt=updated;
		assertEquals(updated, AnnouncementHeaderStatusDisplayItem.resolveTimestamp(a));
		a.startsAt=starts;
		assertEquals(starts, AnnouncementHeaderStatusDisplayItem.resolveTimestamp(a));
		a.publishedAt=published;
		assertEquals(published, AnnouncementHeaderStatusDisplayItem.resolveTimestamp(a));
		assertNull(AnnouncementHeaderStatusDisplayItem.resolveTimestamp(new Announcement()));
	}

	@Test
	public void homeTabBadgeAndOverflowVisibilityContract(){
		assertFalse(HomeTabFragment.hasUnreadAnnouncements(null));
		assertFalse(HomeTabFragment.hasUnreadAnnouncements(Collections.emptyList()));
		assertFalse(HomeTabFragment.hasUnreadAnnouncements(Collections.singletonList(announcement("1", true))));
		assertTrue(HomeTabFragment.hasUnreadAnnouncements(Arrays.asList(announcement("1", true), announcement("2", false))));

		// Unread announcements exist -> toolbar badge shown, overflow hidden
		assertTrue(HomeTabFragment.isToolbarAnnouncementsActionVisible(true));
		assertFalse(HomeTabFragment.isOverflowAnnouncementsVisible(true));

		// No unread announcements / after dismissal -> toolbar badge hidden, overflow shown
		assertFalse(HomeTabFragment.isToolbarAnnouncementsActionVisible(false));
		assertTrue(HomeTabFragment.isOverflowAnnouncementsVisible(false));
	}

	@Test
	public void announcementHeaderLayoutMeetsApi23AndGuardrailConstraints() throws Exception{
		String xml=readRes("src/main/res/layout/display_item_announcement_header.xml");
		assertTrue(xml.contains("@string/sk_mark_as_read"));
		assertFalse("Avoid paddingHorizontal for API 23-25 compatibility", xml.contains("paddingHorizontal"));
		assertFalse("Avoid paddingVertical for API 23-25 compatibility", xml.contains("paddingVertical"));
		assertFalse("Announcement header must not include post overflow menu button", xml.contains("@+id/more"));
	}

	private static Announcement announcement(String id, boolean read){
		Announcement a=new Announcement();
		a.id=id;
		a.read=read;
		a.content="<p>Notice "+id+"</p>";
		return a;
	}

	private static String readRes(String moduleRelative) throws Exception{
		Path direct=Paths.get(moduleRelative);
		Path path=Files.exists(direct) ? direct : Paths.get("mastodon", moduleRelative);
		return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
	}
}
