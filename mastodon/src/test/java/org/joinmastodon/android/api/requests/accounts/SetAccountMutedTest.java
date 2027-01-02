package org.joinmastodon.android.api.requests.accounts;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SetAccountMutedTest{
	private static final Gson GSON=new GsonBuilder()
			.disableHtmlEscaping()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.create();

	@Test
	public void toDurationSecondsReturnsNullForIndefiniteNullOrNegative(){
		assertNull(SetAccountMuted.toDurationSeconds(null));
		assertNull(SetAccountMuted.toDurationSeconds(Duration.ZERO));
		assertNull(SetAccountMuted.toDurationSeconds(Duration.ofSeconds(-10)));
	}

	@Test
	public void toDurationSecondsConvertsAllPresetDurations(){
		assertEquals(Integer.valueOf(300), SetAccountMuted.toDurationSeconds(Duration.ofMinutes(5)));
		assertEquals(Integer.valueOf(1800), SetAccountMuted.toDurationSeconds(Duration.ofMinutes(30)));
		assertEquals(Integer.valueOf(3600), SetAccountMuted.toDurationSeconds(Duration.ofHours(1)));
		assertEquals(Integer.valueOf(21600), SetAccountMuted.toDurationSeconds(Duration.ofHours(6)));
		assertEquals(Integer.valueOf(86400), SetAccountMuted.toDurationSeconds(Duration.ofDays(1)));
		assertEquals(Integer.valueOf(259200), SetAccountMuted.toDurationSeconds(Duration.ofDays(3)));
		assertEquals(Integer.valueOf(604800), SetAccountMuted.toDurationSeconds(Duration.ofDays(7)));
	}

	@Test
	public void timedMuteSerializesDurationAndNotifications(){
		SetAccountMuted.Request body=SetAccountMuted.createMuteRequestBody(Duration.ofHours(6), true);
		JsonObject json=JsonParser.parseString(GSON.toJson(body)).getAsJsonObject();
		assertTrue(json.has("notifications"));
		assertTrue(json.get("notifications").getAsBoolean());
		assertTrue(json.has("duration"));
		assertEquals(21600, json.get("duration").getAsInt());
	}

	@Test
	public void timedMuteWithNotificationsVisibleSerializesBothFields(){
		SetAccountMuted.Request body=SetAccountMuted.createMuteRequestBody(Duration.ofHours(1), false);
		JsonObject json=JsonParser.parseString(GSON.toJson(body)).getAsJsonObject();
		assertTrue(json.has("notifications"));
		assertFalse(json.get("notifications").getAsBoolean());
		assertTrue(json.has("duration"));
		assertEquals(3600, json.get("duration").getAsInt());
	}

	@Test
	public void indefiniteMuteOmitsDurationForOlderServerCompatibility(){
		SetAccountMuted.Request body=SetAccountMuted.createMuteRequestBody(Duration.ZERO, false);
		JsonObject json=JsonParser.parseString(GSON.toJson(body)).getAsJsonObject();
		assertTrue(json.has("notifications"));
		assertFalse(json.get("notifications").getAsBoolean());
		assertFalse("duration should be omitted when indefinite", json.has("duration"));
	}

	@Test
	public void indefiniteMuteDefaultHidesNotificationsAndOmitsDuration(){
		SetAccountMuted.Request body=SetAccountMuted.createMuteRequestBody(Duration.ZERO, true);
		JsonObject json=JsonParser.parseString(GSON.toJson(body)).getAsJsonObject();
		assertTrue(json.has("notifications"));
		assertTrue(json.get("notifications").getAsBoolean());
		assertFalse("duration should be omitted when indefinite", json.has("duration"));
	}

	@Test
	public void muteSheetStringsExist() throws Exception{
		String strings=readRes("src/main/res/values/strings.xml");
		assertTrue(strings.contains("<string name=\"mute_hide_notifications\">Hide notifications</string>"));

		String skStrings=readRes("src/main/res/values/strings_sk.xml");
		assertTrue(skStrings.contains("<string name=\"sk_mute_label\">Duration</string>"));
		assertTrue(skStrings.contains("<string name=\"sk_duration_indefinite\">Indefinite</string>"));
		assertTrue(skStrings.contains("<string name=\"sk_duration_hours_6\">6 hours</string>"));
		assertTrue(skStrings.contains("<string name=\"sk_duration_days_7\">7 days</string>"));
	}

	private static String readRes(String moduleRelative) throws Exception{
		Path direct=Paths.get(moduleRelative);
		Path path=Files.exists(direct) ? direct : Paths.get("mastodon", moduleRelative);
		return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
	}
}
