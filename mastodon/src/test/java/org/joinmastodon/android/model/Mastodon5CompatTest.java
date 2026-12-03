package org.joinmastodon.android.model;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.joinmastodon.android.api.gson.IsoInstantTypeAdapter;
import org.joinmastodon.android.api.gson.IsoLocalDateTypeAdapter;
import org.joinmastodon.android.api.requests.timelines.GetHomeTimeline;
import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for Mastodon 5.0 (API v12) preferences, capabilities, and Home timeline filters.
 */
public class Mastodon5CompatTest{

	private static final Gson GSON=new GsonBuilder()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.registerTypeAdapter(Instant.class, new IsoInstantTypeAdapter())
			.registerTypeAdapter(LocalDate.class, new IsoLocalDateTypeAdapter())
			.create();

	@Test
	public void deserializesMastodon5PreferencesAndSourceSpoilerField(){
		String prefsJson="{"
				+"\"posting:default:visibility\":\"unlisted\","
				+"\"posting:default:sensitive\":false,"
				+"\"posting:default:language\":\"en\","
				+"\"posting:default:spoiler_field\":true,"
				+"\"displaying:own:boosts\":false,"
				+"\"displaying:own:posts\":true"
				+"}";
		Preferences prefs=GSON.fromJson(prefsJson, Preferences.class);
		assertTrue(prefs.postingDefaultSpoilerField);
		assertEquals(Boolean.FALSE, prefs.displayingOwnBoosts);
		assertEquals(Boolean.TRUE, prefs.displayingOwnPosts);

		String sourceJson="{\"note\":\"\",\"fields\":[],\"spoiler_field\":true}";
		Source source=GSON.fromJson(sourceJson, Source.class);
		assertTrue(source.spoilerField);
	}

	@Test
	public void apiVersion12GatesMastodon5Capabilities(){
		InstanceV2 v12=GSON.fromJson(
				"{\"domain\":\"m.social\",\"title\":\"M\",\"description\":\"D\",\"version\":\"5.0.0\",\"registrations\":{\"enabled\":true},\"api_versions\":{\"mastodon\":12}}",
				InstanceV2.class);
		assertTrue(v12.supportsHomeTimelineFiltering());
		assertTrue(v12.supportsDefaultSpoilerField());

		InstanceV2 v11=GSON.fromJson(
				"{\"domain\":\"m.social\",\"title\":\"M\",\"description\":\"D\",\"version\":\"4.7.0\",\"registrations\":{\"enabled\":true},\"api_versions\":{\"mastodon\":11}}",
				InstanceV2.class);
		assertFalse(v11.supportsHomeTimelineFiltering());
		assertFalse(v11.supportsDefaultSpoilerField());
	}

	@Test
	public void homeTimelineFilterQueryParamsMatchMastodon5Spec(){
		assertTrue(GetHomeTimeline.buildFilterQueryParams(false, false, false, false).isEmpty());

		Map<String, String> all=GetHomeTimeline.buildFilterQueryParams(true, true, true, true);
		assertEquals(4, all.size());
		assertEquals("true", all.get("exclude_direct"));
		assertEquals("true", all.get("exclude_reblogs"));
		assertEquals("true", all.get("exclude_quotes"));
		assertEquals("true", all.get("exclude_replies"));

		Map<String, String> partial=GetHomeTimeline.buildFilterQueryParams(false, true, false, true);
		assertEquals(2, partial.size());
		assertEquals("true", partial.get("exclude_reblogs"));
		assertEquals("true", partial.get("exclude_replies"));
		assertFalse(partial.containsKey("exclude_direct"));
		assertFalse(partial.containsKey("exclude_quotes"));
	}
}
