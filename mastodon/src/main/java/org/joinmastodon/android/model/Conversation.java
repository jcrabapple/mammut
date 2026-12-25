package org.joinmastodon.android.model;

import org.joinmastodon.android.api.ObjectValidationException;
import org.joinmastodon.android.api.RequiredField;
import org.parceler.Parcel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Parcel
public class Conversation extends BaseModel implements DisplayItemsParent{
	@RequiredField
	public String id;
	public boolean unread;
	@RequiredField
	public List<Account> accounts;
	public Status lastStatus;

	@Override
	public void postprocess() throws ObjectValidationException{
		super.postprocess();
		if(accounts==null){
			accounts=new ArrayList<>();
		}else{
			for(Account a:accounts){
				if(a!=null)
					a.postprocess();
			}
		}
		if(lastStatus!=null)
			lastStatus.postprocess();
	}

	@Override
	public String getID(){
		return id;
	}

	@Override
	public String getAccountID(){
		if(lastStatus!=null && lastStatus.account!=null)
			return lastStatus.account.id;
		if(accounts!=null && !accounts.isEmpty() && accounts.get(0)!=null)
			return accounts.get(0).id;
		return null;
	}

	/**
	 * Returns a comma-separated list of participant names for display in conversation headers,
	 * preferring display names and falling back to acct/username.
	 */
	public String formatParticipantNames(){
		return formatParticipantNames(accounts);
	}

	public static String formatParticipantNames(List<Account> accounts){
		if(accounts==null || accounts.isEmpty())
			return "";
		StringBuilder sb=new StringBuilder();
		for(Account a:accounts){
			if(a==null)
				continue;
			String name=a.displayName!=null && !a.displayName.isEmpty()
					? a.displayName
					: (a.acct!=null && !a.acct.isEmpty() ? "@"+a.acct : (a.username!=null ? "@"+a.username : ""));
			if(name.isEmpty())
				continue;
			if(sb.length()>0)
				sb.append(", ");
			sb.append(name);
		}
		return sb.toString();
	}

	public List<Emoji> collectParticipantEmojis(){
		if(accounts==null || accounts.isEmpty())
			return Collections.emptyList();
		ArrayList<Emoji> emojis=new ArrayList<>();
		for(Account a:accounts){
			if(a!=null && a.emojis!=null && !a.emojis.isEmpty())
				emojis.addAll(a.emojis);
		}
		return emojis;
	}

	/**
	 * Returns the sort timestamp in epoch seconds, or 0 when {@link #lastStatus} or its timestamp is absent.
	 */
	public long getSortEpochSeconds(){
		if(lastStatus!=null && lastStatus.createdAt!=null)
			return lastStatus.createdAt.getEpochSecond();
		return 0L;
	}
}
