package org.joinmastodon.android.fragments.drafts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.joinmastodon.android.api.gson.IsoInstantTypeAdapter;
import org.joinmastodon.android.api.requests.statuses.UpdateScheduledStatus;
import org.joinmastodon.android.fragments.drafts.DraftsListFragment.ScheduledListUpdater;
import org.joinmastodon.android.model.ScheduledStatus;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Unit tests for scheduled status list updates, UpdateScheduledStatus JSON
 * serialization, and scheduled edit/menu XML resources.
 */
public class ScheduledStatusUpdatedTest{

	private static ScheduledStatus scheduled(String id, String isoTime, String text){
		ScheduledStatus s=new ScheduledStatus();
		s.id=id;
		s.scheduledAt=Instant.parse(isoTime);
		s.params=new ScheduledStatus.Params();
		s.params.text=text;
		return s;
	}

	@Test
	public void inPlaceRescheduleReplacesItemAndSortsSoonestFirst(){
		List<ScheduledStatus> list=new ArrayList<>();
		list.add(scheduled("1", "2027-01-03T10:00:00Z", "First"));
		list.add(scheduled("2", "2027-01-03T12:00:00Z", "Second"));

		ScheduledStatus rescheduled=scheduled("1", "2027-01-03T15:00:00Z", "First");
		ScheduledListUpdater.applyUpdate(list, "1", rescheduled);

		assertEquals(2, list.size());
		assertEquals("2", list.get(0).id);
		assertEquals("1", list.get(1).id);
		assertEquals(Instant.parse("2027-01-03T15:00:00Z"), list.get(1).scheduledAt);
	}

	@Test
	public void contentReplacementRemovesOldIdAndInsertsNewIdSorted(){
		List<ScheduledStatus> list=new ArrayList<>();
		list.add(scheduled("1", "2027-01-03T10:00:00Z", "Old text"));
		list.add(scheduled("2", "2027-01-03T12:00:00Z", "Second"));

		ScheduledStatus replacement=scheduled("3", "2027-01-03T11:00:00Z", "Updated text");
		ScheduledListUpdater.applyUpdate(list, "1", replacement);

		assertEquals(2, list.size());
		assertEquals("3", list.get(0).id);
		assertEquals("Updated text", list.get(0).params.text);
		assertEquals("2", list.get(1).id);
	}

	@Test
	public void partialDeleteFailureKeepsOldItemAndAddsNewItemSorted(){
		List<ScheduledStatus> list=new ArrayList<>();
		list.add(scheduled("1", "2027-01-03T10:00:00Z", "Old text"));

		ScheduledStatus replacement=scheduled("2", "2027-01-03T09:00:00Z", "New text");
		ScheduledListUpdater.applyUpdate(list, null, replacement);

		assertEquals(2, list.size());
		assertEquals("2", list.get(0).id);
		assertEquals("1", list.get(1).id);
	}

	@Test
	public void updateScheduledStatusRequestSerializesScheduledAtInSnakeCase(){
		Gson gson=new GsonBuilder()
				.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
				.registerTypeAdapter(Instant.class, new IsoInstantTypeAdapter())
				.create();
		UpdateScheduledStatus.Request req=new UpdateScheduledStatus.Request(Instant.parse("2027-01-03T18:00:00Z"));
		assertEquals("{\"scheduled_at\":\"2027-01-03T18:00:00Z\"}", gson.toJson(req));
	}

	@Test
	public void scheduledRowMenuHasEditRescheduleAndCancel() throws IOException{
		String xml=readResource("src/main/res/menu/scheduled_row.xml");
		assertTrue(xml.contains("android:id=\"@+id/edit\""));
		assertTrue(xml.contains("android:id=\"@+id/reschedule\""));
		assertTrue(xml.contains("android:id=\"@+id/cancel\""));
	}

	@Test
	public void composeLayoutHasScheduledBannerWithApi23SafePadding() throws IOException{
		String xml=readResource("src/main/res/layout/fragment_compose.xml");
		assertTrue(xml.contains("android:id=\"@+id/scheduled_banner\""));
		assertTrue(xml.contains("android:id=\"@+id/scheduled_banner_text\""));
		assertTrue(xml.contains("android:id=\"@+id/scheduled_banner_change\""));
		// Extract the scheduled_banner block and ensure it avoids paddingHorizontal (API 26+)
		int start=xml.indexOf("android:id=\"@+id/scheduled_banner\"");
		int end=xml.indexOf("NestedRecyclerScrollView", start);
		String bannerXml=xml.substring(start, end);
		assertFalse(bannerXml.contains("android:paddingHorizontal"));
		assertTrue(bannerXml.contains("android:paddingStart"));
		assertTrue(bannerXml.contains("android:paddingEnd"));
	}

	private static String readResource(String relative) throws IOException{
		Path direct=Paths.get(relative);
		Path resolved=Files.exists(direct) ? direct : Paths.get("mastodon", relative);
		return new String(Files.readAllBytes(resolved), StandardCharsets.UTF_8);
	}
}
