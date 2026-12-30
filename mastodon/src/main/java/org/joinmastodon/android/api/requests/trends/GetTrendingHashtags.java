package org.joinmastodon.android.api.requests.trends;

import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.model.Hashtag;

import java.util.List;

public class GetTrendingHashtags extends MastodonAPIRequest<List<Hashtag>>{
	public GetTrendingHashtags(int limit){
		// MAMMUT: /api/v1/trends is deprecated on Mastodon 3.5+ (sends Deprecation header); use /trends/tags.
		super(HttpMethod.GET, "/trends/tags", new TypeToken<>(){});
		addQueryParameter("limit", limit+"");
	}
}
