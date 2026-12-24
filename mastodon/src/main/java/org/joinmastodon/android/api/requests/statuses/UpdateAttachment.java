package org.joinmastodon.android.api.requests.statuses;

import androidx.annotation.Nullable;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.model.Attachment;

public class UpdateAttachment extends MastodonAPIRequest<Attachment>{
	public UpdateAttachment(String id, String description){
		this(id, description, null);
	}

	public UpdateAttachment(String id, String description, @Nullable String focus){
		super(HttpMethod.PUT, "/media/"+id, Attachment.class);
		setRequestBody(new Body(description, focus));
	}

	private static class Body{
		public String description;
		public String focus;

		public Body(String description, String focus){
			this.description=description;
			this.focus=focus;
		}
	}
}
