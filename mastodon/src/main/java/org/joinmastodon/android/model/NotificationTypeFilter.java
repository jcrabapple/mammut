package org.joinmastodon.android.model;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Pure-Java rules and helpers for per-account notification type filtering.
 *
 * Safety/moderation notifications ({@link NotificationType#SEVERED_RELATIONSHIPS},
 * {@link NotificationType#MODERATION_WARNING}) and admin notifications remain included
 * by default and are never excluded by user type-filter preferences.
 */
public final class NotificationTypeFilter{
	public static final List<NotificationType> TOGGLEABLE_TYPES=List.of(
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

	private static final EnumSet<NotificationType> TOGGLEABLE_SET=EnumSet.copyOf(TOGGLEABLE_TYPES);

	private NotificationTypeFilter(){
	}

	/**
	 * Returns a sanitized copy of {@code excluded} containing only toggleable types.
	 * If {@code excluded} is null, empty, or excludes every toggleable type, returns an empty set
	 * so at least one notification type remains enabled.
	 */
	public static EnumSet<NotificationType> sanitizeExcluded(EnumSet<NotificationType> excluded){
		EnumSet<NotificationType> sanitized=EnumSet.noneOf(NotificationType.class);
		if(excluded!=null){
			for(NotificationType type:excluded){
				if(type!=null && TOGGLEABLE_SET.contains(type)){
					sanitized.add(type);
				}
			}
		}
		if(!hasAnyToggleableIncluded(sanitized)){
			sanitized.clear();
		}
		return sanitized;
	}

	/**
	 * Returns {@code true} iff at least one toggleable notification type is not excluded.
	 */
	public static boolean hasAnyToggleableIncluded(EnumSet<NotificationType> excluded){
		if(excluded==null || excluded.isEmpty())
			return true;
		for(NotificationType type:TOGGLEABLE_TYPES){
			if(!excluded.contains(type))
				return true;
		}
		return false;
	}

	/**
	 * Returns {@code true} iff at least one toggleable notification type is currently excluded.
	 */
	public static boolean hasActiveFilter(EnumSet<NotificationType> excluded){
		return !sanitizeExcluded(excluded).isEmpty();
	}

	/**
	 * Computes the full set of included {@link NotificationType} values for API requests
	 * and defensive client-side filtering.
	 */
	public static EnumSet<NotificationType> toIncludedTypes(EnumSet<NotificationType> excluded){
		return EnumSet.complementOf(sanitizeExcluded(excluded));
	}

	/**
	 * Returns a deterministic canonical signature for {@code includeTypes} suitable for
	 * cache invalidation in the SQLite {@code misc} table.
	 */
	public static String signature(EnumSet<NotificationType> includeTypes){
		EnumSet<NotificationType> normalized=includeTypes==null || includeTypes.isEmpty()
				? EnumSet.allOf(NotificationType.class)
				: includeTypes;
		return normalized.stream()
				.map(Enum::name)
				.collect(Collectors.joining(","));
	}

	/**
	 * Defensively filters v2 {@link NotificationGroup} items to only those whose type is in
	 * {@code includeTypes}.
	 */
	public static List<NotificationGroup> filterGroups(List<NotificationGroup> groups, EnumSet<NotificationType> includeTypes){
		if(groups==null || groups.isEmpty())
			return new ArrayList<>();
		EnumSet<NotificationType> allowed=includeTypes==null || includeTypes.isEmpty()
				? EnumSet.allOf(NotificationType.class)
				: includeTypes;
		ArrayList<NotificationGroup> filtered=new ArrayList<>(groups.size());
		for(NotificationGroup group:groups){
			if(group!=null && group.type!=null && allowed.contains(group.type)){
				filtered.add(group);
			}
		}
		return filtered;
	}

	/**
	 * Defensively filters v1 {@link Notification} items to only those whose type is in
	 * {@code includeTypes}.
	 */
	public static List<Notification> filterNotifications(List<Notification> notifications, EnumSet<NotificationType> includeTypes){
		if(notifications==null || notifications.isEmpty())
			return new ArrayList<>();
		EnumSet<NotificationType> allowed=includeTypes==null || includeTypes.isEmpty()
				? EnumSet.allOf(NotificationType.class)
				: includeTypes;
		ArrayList<Notification> filtered=new ArrayList<>(notifications.size());
		for(Notification n:notifications){
			if(n!=null && n.type!=null && allowed.contains(n.type)){
				filtered.add(n);
			}
		}
		return filtered;
	}
}
