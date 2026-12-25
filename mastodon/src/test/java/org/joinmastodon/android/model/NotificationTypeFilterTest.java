package org.joinmastodon.android.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.api.ApiUtils;
import org.joinmastodon.android.api.gson.SafeEnumSetTypeAdapterFactory;
import org.junit.Test;

import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

public class NotificationTypeFilterTest{

	@Test
	public void toggleableTypesMatchExpectedSetAndExcludeSafetyAndAdminTypes(){
		EnumSet<NotificationType> expected=EnumSet.of(
				NotificationType.FAVORITE,
				NotificationType.REBLOG,
				NotificationType.FOLLOW,
				NotificationType.FOLLOW_REQUEST,
				NotificationType.POLL,
				NotificationType.STATUS,
				NotificationType.UPDATE,
				NotificationType.QUOTE,
				NotificationType.QUOTED_UPDATE,
				NotificationType.MENTION
		);
		assertEquals(expected.size(), NotificationTypeFilter.TOGGLEABLE_TYPES.size());
		assertEquals(expected, EnumSet.copyOf(NotificationTypeFilter.TOGGLEABLE_TYPES));
		assertFalse(NotificationTypeFilter.TOGGLEABLE_TYPES.contains(NotificationType.SEVERED_RELATIONSHIPS));
		assertFalse(NotificationTypeFilter.TOGGLEABLE_TYPES.contains(NotificationType.MODERATION_WARNING));
		assertFalse(NotificationTypeFilter.TOGGLEABLE_TYPES.contains(NotificationType.ADMIN_SIGN_UP));
		assertFalse(NotificationTypeFilter.TOGGLEABLE_TYPES.contains(NotificationType.ADMIN_REPORT));
	}

	@Test
	public void sanitizeExcludedStripsNonToggleableTypesAndResetsAllExcluded(){
		EnumSet<NotificationType> withSafety=EnumSet.of(
				NotificationType.FAVORITE,
				NotificationType.SEVERED_RELATIONSHIPS,
				NotificationType.MODERATION_WARNING
		);
		EnumSet<NotificationType> sanitized=NotificationTypeFilter.sanitizeExcluded(withSafety);
		assertEquals(EnumSet.of(NotificationType.FAVORITE), sanitized);

		EnumSet<NotificationType> allToggleable=EnumSet.copyOf(NotificationTypeFilter.TOGGLEABLE_TYPES);
		assertFalse(NotificationTypeFilter.hasAnyToggleableIncluded(allToggleable));
		assertTrue(NotificationTypeFilter.sanitizeExcluded(allToggleable).isEmpty());
	}

	@Test
	public void hasAnyToggleableIncludedAllowsSingleRemainingType(){
		EnumSet<NotificationType> excluded=EnumSet.copyOf(NotificationTypeFilter.TOGGLEABLE_TYPES);
		excluded.remove(NotificationType.MENTION);
		assertTrue(NotificationTypeFilter.hasAnyToggleableIncluded(excluded));
		assertTrue(NotificationTypeFilter.hasActiveFilter(excluded));
		assertEquals(excluded, NotificationTypeFilter.sanitizeExcluded(excluded));
	}

	@Test
	public void toIncludedTypesProducesExpectedApiQueryParamsAndKeepsSafetyTypes(){
		EnumSet<NotificationType> excluded=EnumSet.of(NotificationType.FAVORITE, NotificationType.REBLOG);
		EnumSet<NotificationType> included=NotificationTypeFilter.toIncludedTypes(excluded);

		assertFalse(included.contains(NotificationType.FAVORITE));
		assertFalse(included.contains(NotificationType.REBLOG));
		assertTrue(included.contains(NotificationType.MENTION));
		assertTrue(included.contains(NotificationType.FOLLOW));
		assertTrue(included.contains(NotificationType.POLL));
		assertTrue(included.contains(NotificationType.QUOTE));
		assertTrue(included.contains(NotificationType.SEVERED_RELATIONSHIPS));
		assertTrue(included.contains(NotificationType.MODERATION_WARNING));

		List<String> includeStrings=ApiUtils.enumSetToStrings(included, NotificationType.class);
		List<String> excludeStrings=ApiUtils.enumSetToStrings(EnumSet.complementOf(included), NotificationType.class);
		assertFalse(includeStrings.contains("favourite"));
		assertFalse(includeStrings.contains("reblog"));
		assertTrue(includeStrings.contains("mention"));
		assertTrue(includeStrings.contains("severed_relationships"));
		assertTrue(includeStrings.contains("moderation_warning"));
		assertEquals(List.of("reblog", "favourite"), excludeStrings);
	}

	@Test
	public void signatureChangesWhenFilterChangesAndIsDeterministic(){
		EnumSet<NotificationType> all=NotificationTypeFilter.toIncludedTypes(EnumSet.noneOf(NotificationType.class));
		EnumSet<NotificationType> noFavs=NotificationTypeFilter.toIncludedTypes(EnumSet.of(NotificationType.FAVORITE));
		EnumSet<NotificationType> noFavsCopy=NotificationTypeFilter.toIncludedTypes(EnumSet.of(NotificationType.FAVORITE));

		assertEquals(NotificationTypeFilter.signature(noFavs), NotificationTypeFilter.signature(noFavsCopy));
		assertNotEquals(NotificationTypeFilter.signature(all), NotificationTypeFilter.signature(noFavs));
	}

	@Test
	public void filterGroupsDefensivelyHidesExcludedAndNullTypes(){
		NotificationGroup fav=new NotificationGroup();
		fav.type=NotificationType.FAVORITE;
		NotificationGroup mention=new NotificationGroup();
		mention.type=NotificationType.MENTION;
		NotificationGroup warning=new NotificationGroup();
		warning.type=NotificationType.MODERATION_WARNING;
		NotificationGroup unknown=new NotificationGroup();
		unknown.type=null;

		EnumSet<NotificationType> include=NotificationTypeFilter.toIncludedTypes(EnumSet.of(NotificationType.FAVORITE));
		List<NotificationGroup> filtered=NotificationTypeFilter.filterGroups(Arrays.asList(fav, mention, warning, unknown, null), include);
		assertEquals(2, filtered.size());
		assertEquals(NotificationType.MENTION, filtered.get(0).type);
		assertEquals(NotificationType.MODERATION_WARNING, filtered.get(1).type);
	}

	@Test
	public void filterNotificationsDefensivelyHidesExcludedAndNullTypes(){
		Notification boost=new Notification();
		boost.type=NotificationType.REBLOG;
		Notification poll=new Notification();
		poll.type=NotificationType.POLL;
		Notification severed=new Notification();
		severed.type=NotificationType.SEVERED_RELATIONSHIPS;
		Notification unknown=new Notification();
		unknown.type=null;

		EnumSet<NotificationType> include=NotificationTypeFilter.toIncludedTypes(EnumSet.of(NotificationType.REBLOG));
		List<Notification> filtered=NotificationTypeFilter.filterNotifications(Arrays.asList(boost, poll, severed, unknown, null), include);
		assertEquals(2, filtered.size());
		assertEquals(NotificationType.POLL, filtered.get(0).type);
		assertEquals(NotificationType.SEVERED_RELATIONSHIPS, filtered.get(1).type);
	}

	@Test
	public void enumSetJsonRoundTripsAndIgnoresUnknownValues(){
		Gson gson=new GsonBuilder()
				.disableHtmlEscaping()
				.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
				.registerTypeAdapterFactory(new SafeEnumSetTypeAdapterFactory())
				.create();
		Type type=new TypeToken<EnumSet<NotificationType>>(){}.getType();

		EnumSet<NotificationType> excluded=EnumSet.of(NotificationType.FAVORITE, NotificationType.REBLOG);
		String json=gson.toJson(excluded, type);
		EnumSet<NotificationType> decoded=NotificationTypeFilter.sanitizeExcluded(gson.fromJson(json, type));
		assertEquals(excluded, decoded);

		EnumSet<NotificationType> withUnknown=NotificationTypeFilter.sanitizeExcluded(
				gson.fromJson("[\"favourite\",\"future_type\",\"moderation_warning\"]", type));
		assertEquals(EnumSet.of(NotificationType.FAVORITE), withUnknown);
	}
}
