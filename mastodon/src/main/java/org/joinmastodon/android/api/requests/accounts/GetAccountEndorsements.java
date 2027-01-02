package org.joinmastodon.android.api.requests.accounts;

import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.api.requests.HeaderPaginationRequest;
import org.joinmastodon.android.model.Account;

import java.util.LinkedHashMap;
import java.util.Map;

public class GetAccountEndorsements extends HeaderPaginationRequest<Account>{
	public GetAccountEndorsements(String id, String maxID, int limit){
		super(HttpMethod.GET, buildPath(id), new TypeToken<>(){});
		for(Map.Entry<String, String> entry:buildQueryParameters(maxID, limit).entrySet()){
			addQueryParameter(entry.getKey(), entry.getValue());
		}
	}

	static String buildPath(String id){
		return "/accounts/"+id+"/endorsements";
	}

	static Map<String, String> buildQueryParameters(String maxID, int limit){
		LinkedHashMap<String, String> params=new LinkedHashMap<>();
		if(maxID!=null)
			params.put("max_id", maxID);
		if(limit>0)
			params.put("limit", limit+"");
		return params;
	}
}
