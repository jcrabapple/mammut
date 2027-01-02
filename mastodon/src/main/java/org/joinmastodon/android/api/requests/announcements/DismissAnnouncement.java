package org.joinmastodon.android.api.requests.announcements;

import org.joinmastodon.android.api.MastodonAPIRequest;

public class DismissAnnouncement extends MastodonAPIRequest<Object> {
	public DismissAnnouncement(String id) {
		super(HttpMethod.POST, buildPath(id), Object.class);
		setRequestBody(new Object());
	}

	public static String buildPath(String id) {
		return "/announcements/" + id + "/dismiss";
	}
}
