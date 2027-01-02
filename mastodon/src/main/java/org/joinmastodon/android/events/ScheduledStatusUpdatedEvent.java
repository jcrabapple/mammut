package org.joinmastodon.android.events;

import androidx.annotation.Nullable;

import org.joinmastodon.android.model.ScheduledStatus;

/**
 * Posted when a scheduled post is rescheduled in place or replaced by a new
 * scheduled post after editing its content.
 */
public class ScheduledStatusUpdatedEvent{
	/**
	 * The previous scheduled status ID to remove from the list, or {@code null}
	 * when the new scheduled post should be added without removing an older copy.
	 */
	@Nullable
	public final String oldId;
	public final ScheduledStatus scheduledStatus;
	public final String accountID;

	public ScheduledStatusUpdatedEvent(@Nullable String oldId, ScheduledStatus scheduledStatus, String accountID){
		this.oldId=oldId;
		this.scheduledStatus=scheduledStatus;
		this.accountID=accountID;
	}
}
