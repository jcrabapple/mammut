package org.joinmastodon.android.events;

public class HomeMarkerUpdatedEvent{
	public final String accountID;
	public final String marker;

	public HomeMarkerUpdatedEvent(String accountID, String marker){
		this.accountID=accountID;
		this.marker=marker;
	}
}
