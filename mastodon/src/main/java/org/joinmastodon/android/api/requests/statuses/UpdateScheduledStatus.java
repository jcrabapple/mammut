package org.joinmastodon.android.api.requests.statuses;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.model.ScheduledStatus;

import java.time.Instant;

/**
 * MAMMUT: Updates the scheduled publish time of an existing scheduled post
 * via {@code PUT /api/v1/scheduled_statuses/:id}.
 */
public class UpdateScheduledStatus extends MastodonAPIRequest<ScheduledStatus>{
	public UpdateScheduledStatus(String id, Instant scheduledAt){
		super(HttpMethod.PUT, "/scheduled_statuses/"+id, ScheduledStatus.class);
		setRequestBody(new Request(scheduledAt));
	}

	public static class Request{
		public Instant scheduledAt;

		public Request(Instant scheduledAt){
			this.scheduledAt=scheduledAt;
		}
	}
}
