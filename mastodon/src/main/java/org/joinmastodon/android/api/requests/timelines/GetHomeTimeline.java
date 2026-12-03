package org.joinmastodon.android.api.requests.timelines;

import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.model.Status;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class GetHomeTimeline extends MastodonAPIRequest<List<Status>>{
	private boolean excludeDirect, excludeReblogs, excludeQuotes, excludeReplies;

	public GetHomeTimeline(String maxID, String minID, int limit, String sinceID){
		super(HttpMethod.GET, "/timelines/home", new TypeToken<>(){});
		if(maxID!=null)
			addQueryParameter("max_id", maxID);
		if(minID!=null)
			addQueryParameter("min_id", minID);
		if(sinceID!=null)
			addQueryParameter("since_id", sinceID);
		if(limit>0)
			addQueryParameter("limit", ""+limit);
		removeUnsupportedItems=true;
	}

	/**
	 * MAMMUT: Pure mapping of Mastodon 5.0 (API v12+) Home timeline exclusion flags to query
	 * parameters ({@code GET /api/v1/timelines/home}).
	 */
	public static Map<String, String> buildFilterQueryParams(
			boolean excludeDirect,
			boolean excludeReblogs,
			boolean excludeQuotes,
			boolean excludeReplies){
		LinkedHashMap<String, String> params=new LinkedHashMap<>();
		if(excludeDirect)
			params.put("exclude_direct", "true");
		if(excludeReblogs)
			params.put("exclude_reblogs", "true");
		if(excludeQuotes)
			params.put("exclude_quotes", "true");
		if(excludeReplies)
			params.put("exclude_replies", "true");
		return params;
	}

	/** MAMMUT: Mastodon 5.0 (API v12+) server-side home feed exclusion filters. */
	public GetHomeTimeline applyServerFilters(boolean excludeDirect, boolean excludeReblogs, boolean excludeQuotes, boolean excludeReplies){
		for(Map.Entry<String, String> e:buildFilterQueryParams(excludeDirect, excludeReblogs, excludeQuotes, excludeReplies).entrySet()){
			addQueryParameter(e.getKey(), e.getValue());
		}
		this.excludeDirect|=excludeDirect;
		this.excludeReblogs|=excludeReblogs;
		this.excludeQuotes|=excludeQuotes;
		this.excludeReplies|=excludeReplies;
		return this;
	}

	public GetHomeTimeline excludeDirect(){
		return excludeDirect ? this : applyServerFilters(true, false, false, false);
	}

	public GetHomeTimeline excludeReblogs(){
		return excludeReblogs ? this : applyServerFilters(false, true, false, false);
	}

	public GetHomeTimeline excludeQuotes(){
		return excludeQuotes ? this : applyServerFilters(false, false, true, false);
	}

	public GetHomeTimeline excludeReplies(){
		return excludeReplies ? this : applyServerFilters(false, false, false, true);
	}
}
