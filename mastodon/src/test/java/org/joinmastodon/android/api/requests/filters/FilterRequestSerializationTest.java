package org.joinmastodon.android.api.requests.filters;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.api.gson.IsoInstantTypeAdapter;
import org.joinmastodon.android.api.gson.IsoLocalDateTypeAdapter;
import org.joinmastodon.android.api.gson.SafeEnumSetTypeAdapterFactory;
import org.joinmastodon.android.model.FilterAction;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.FilterKeyword;
import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FilterRequestSerializationTest{
	private static final Gson GSON=new GsonBuilder()
			.disableHtmlEscaping()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.registerTypeAdapter(Instant.class, new IsoInstantTypeAdapter())
			.registerTypeAdapter(LocalDate.class, new IsoLocalDateTypeAdapter())
			.registerTypeAdapterFactory(new SafeEnumSetTypeAdapterFactory())
			.create();

	@Test
	public void updateFilterOmitsExpiresInForNegativeAndZeroValues(){
		FilterKeyword word=new FilterKeyword();
		word.id="kw1";
		word.keyword="spoiler";
		word.wholeWord=false;

		FilterRequest negativeBody=UpdateFilter.buildRequestBody(
				"Expired Filter",
				EnumSet.of(FilterContext.HOME),
				FilterAction.WARN,
				-3600,
				List.of(word),
				List.of("kw-deleted")
		);
		assertNull(negativeBody.expiresIn);

		JsonObject negativeJson=JsonParser.parseString(GSON.toJson(negativeBody)).getAsJsonObject();
		assertFalse(negativeJson.has("expires_in"));
		assertEquals("Expired Filter", negativeJson.get("title").getAsString());

		JsonArray keywords=negativeJson.getAsJsonArray("keywords_attributes");
		assertEquals(2, keywords.size());
		assertEquals("kw1", keywords.get(0).getAsJsonObject().get("id").getAsString());
		assertEquals("spoiler", keywords.get(0).getAsJsonObject().get("keyword").getAsString());
		assertFalse(keywords.get(0).getAsJsonObject().get("whole_word").getAsBoolean());
		assertEquals("kw-deleted", keywords.get(1).getAsJsonObject().get("id").getAsString());
		assertTrue(keywords.get(1).getAsJsonObject().get("_destroy").getAsBoolean());

		FilterRequest zeroBody=UpdateFilter.buildRequestBody(
				"Forever Filter",
				EnumSet.of(FilterContext.HOME),
				FilterAction.WARN,
				0,
				Collections.emptyList(),
				Collections.emptyList()
		);
		assertNull(zeroBody.expiresIn);
		JsonObject zeroJson=JsonParser.parseString(GSON.toJson(zeroBody)).getAsJsonObject();
		assertFalse(zeroJson.has("expires_in"));
	}

	@Test
	public void updateFilterSerializesPositiveExpiresIn(){
		FilterRequest futureBody=UpdateFilter.buildRequestBody(
				"Active Filter",
				EnumSet.of(FilterContext.HOME, FilterContext.NOTIFICATIONS),
				FilterAction.HIDE,
				7200,
				Collections.emptyList(),
				Collections.emptyList()
		);
		assertEquals(Integer.valueOf(7200), futureBody.expiresIn);

		JsonObject json=JsonParser.parseString(GSON.toJson(futureBody)).getAsJsonObject();
		assertTrue(json.has("expires_in"));
		assertEquals(7200, json.get("expires_in").getAsInt());
	}

	@Test
	public void createFilterOmitsNonPositiveExpiresInAndSerializesPositiveExpiresIn(){
		FilterRequest negativeBody=CreateFilter.buildRequestBody(
				"New Filter",
				EnumSet.of(FilterContext.PUBLIC),
				FilterAction.WARN,
				-10,
				Collections.emptyList()
		);
		assertNull(negativeBody.expiresIn);
		assertFalse(JsonParser.parseString(GSON.toJson(negativeBody)).getAsJsonObject().has("expires_in"));

		FilterRequest positiveBody=CreateFilter.buildRequestBody(
				"New Filter",
				EnumSet.of(FilterContext.PUBLIC),
				FilterAction.WARN,
				1800,
				Collections.emptyList()
		);
		assertEquals(Integer.valueOf(1800), positiveBody.expiresIn);
		assertEquals(1800, JsonParser.parseString(GSON.toJson(positiveBody)).getAsJsonObject().get("expires_in").getAsInt());
	}
}
