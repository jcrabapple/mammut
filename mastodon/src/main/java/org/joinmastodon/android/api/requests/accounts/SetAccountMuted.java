package org.joinmastodon.android.api.requests.accounts;

import androidx.annotation.Nullable;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.model.Relationship;

import java.time.Duration;

public class SetAccountMuted extends MastodonAPIRequest<Relationship>{
	public SetAccountMuted(String id, boolean muted){
		this(id, muted, Duration.ZERO, true);
	}

	public SetAccountMuted(String id, boolean muted, @Nullable Duration duration, boolean notifications){
		super(HttpMethod.POST, "/accounts/"+id+"/"+(muted ? "mute" : "unmute"), Relationship.class);
		if(muted)
			setRequestBody(createMuteRequestBody(duration, notifications));
		else
			setRequestBody(new Object());
	}

	@Nullable
	static Integer toDurationSeconds(@Nullable Duration duration){
		if(duration==null || duration.isZero() || duration.isNegative())
			return null;
		long seconds=duration.getSeconds();
		return seconds>Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) seconds;
	}

	static Request createMuteRequestBody(@Nullable Duration duration, boolean notifications){
		return new Request(notifications, toDurationSeconds(duration));
	}

	static class Request{
		public boolean notifications;
		@Nullable
		public Integer duration;

		public Request(boolean notifications, @Nullable Integer duration){
			this.notifications=notifications;
			this.duration=duration;
		}
	}
}
