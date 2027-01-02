package org.joinmastodon.android.fragments;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.View;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.accounts.GetAccountEndorsements;
import org.joinmastodon.android.api.requests.accounts.GetAccountFeaturedHashtags;
import org.joinmastodon.android.api.requests.accounts.GetAccountStatuses;
import org.joinmastodon.android.fragments.account_list.EndorsedAccountsListFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.HeaderPaginationList;
import org.joinmastodon.android.model.SearchResult;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.displayitems.AccountStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.FooterStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.HashtagStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.SectionHeaderStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.utils.BundleIntentCompat;
import org.parceler.Parcels;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.api.SimpleCallback;

public class ProfileFeaturedFragment extends BaseStatusListFragment<SearchResult>{
	private Account profileAccount;
	private List<Hashtag> featuredTags;
	private List<Account> endorsedAccounts;
	private List<Status> pinnedStatuses;
	private boolean tagsLoaded, statusesLoaded, accountsLoaded;

	public ProfileFeaturedFragment(){
		setListLayoutId(R.layout.recycler_fragment_no_refresh);
	}

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		profileAccount=Parcels.unwrap(BundleIntentCompat.getParcelable(getArguments(), "profileAccount", Parcelable.class));
	}

	@Override
	protected List<StatusDisplayItem> buildDisplayItems(SearchResult s){
		ArrayList<StatusDisplayItem> items=switch(s.type){
			case ACCOUNT -> new ArrayList<>(Collections.singletonList(new AccountStatusDisplayItem(s.id, this, getActivity(), s.account, accountID)));
			case HASHTAG -> new ArrayList<>(Collections.singletonList(new HashtagStatusDisplayItem(s.id, this, getActivity(), s.hashtag)));
			case STATUS -> StatusDisplayItem.buildItems(this, s.status, accountID, s, knownAccounts, true);
		};

		if(s.firstInSection){
			items.add(0, new SectionHeaderStatusDisplayItem(this, getActivity(), getString(switch(s.type){
				case ACCOUNT -> R.string.profile_endorsed_accounts;
				case HASHTAG -> R.string.hashtags;
				case STATUS -> R.string.posts;
			}), getString(R.string.view_all), switch(s.type){
				case ACCOUNT -> (Runnable)this::showAllEndorsedAccounts;
				case HASHTAG -> (Runnable)this::showAllFeaturedHashtags;
				case STATUS -> (Runnable)this::showAllPinnedPosts;
			}));
		}

		return items;
	}

	@Override
	protected void addAccountToKnown(SearchResult s){
		Account acc=switch(s.type){
			case ACCOUNT -> s.account;
			case STATUS -> s.status.account;
			case HASHTAG -> null;
		};
		if(acc!=null && !knownAccounts.containsKey(acc.id))
			knownAccounts.put(acc.id, acc);
	}

	@Override
	protected Status asStatus(SearchResult s){
		return s.type==SearchResult.Type.STATUS ? s.status : null;
	}

	@Override
	public void onItemClick(String id){
		SearchResult res=getResultByID(id);
		if(res==null)
			return;
		switch(res.type){
			case ACCOUNT -> {
				Bundle args=new Bundle();
				args.putString("account", accountID);
				args.putParcelable("profileAccount", Parcels.wrap(res.account));
				Nav.go(getActivity(), ProfileFragment.class, args);
			}
			case HASHTAG -> {
				Bundle args=new Bundle();
				args.putParcelable("targetAccount", Parcels.wrap(profileAccount));
				args.putParcelable("hashtag", Parcels.wrap(res.hashtag));
				args.putString("account", accountID);
				Nav.go(getActivity(), HashtagFeaturedTimelineFragment.class, args);
			}
			case STATUS -> {
				Status status=res.status.getContentStatus();
				Bundle args=new Bundle();
				args.putString("account", accountID);
				args.putParcelable("status", Parcels.wrap(status));
				if(status.inReplyToAccountId!=null && knownAccounts.containsKey(status.inReplyToAccountId))
					args.putParcelable("inReplyToAccount", Parcels.wrap(knownAccounts.get(status.inReplyToAccountId)));
				Nav.go(getActivity(), ThreadFragment.class, args);
			}
		}
	}

	@Override
	protected void doLoadData(int offset, int count){
		if(!statusesLoaded){
			new GetAccountStatuses(profileAccount.id, null, null, 2, GetAccountStatuses.Filter.PINNED, null)
					 .setCallback(new SimpleCallback<>(this){
						  @Override
						  public void onSuccess(List<Status> result){
							  pinnedStatuses=result;
							  statusesLoaded=true;
							  onOneApiRequestCompleted();
						  }
					 })
					 .exec(accountID);
		}
		if(!tagsLoaded){
			new GetAccountFeaturedHashtags(profileAccount.id)
					 .setCallback(new SimpleCallback<>(this){
						  @Override
						  public void onSuccess(List<Hashtag> result){
							  featuredTags=result;
							  tagsLoaded=true;
							  onOneApiRequestCompleted();
						  }
					 })
					 .exec(accountID);
		}
		if(!accountsLoaded){
			new GetAccountEndorsements(profileAccount.id, null, 5)
					 .setCallback(new Callback<>(){
						  @Override
						  public void onSuccess(HeaderPaginationList<Account> result){
							  endorsedAccounts=result!=null ? result : Collections.emptyList();
							  accountsLoaded=true;
							  onOneApiRequestCompleted();
						  }

						  @Override
						  public void onError(ErrorResponse error){
							  endorsedAccounts=fallbackEndorsedAccountsOnError();
							  accountsLoaded=true;
							  onOneApiRequestCompleted();
						  }
					 })
					 .exec(accountID);
		}
	}

	@Override
	protected void onShown(){
		super.onShown();
		if(!getArguments().getBoolean("noAutoLoad") && !loaded && !dataLoading)
			loadData();
	}

	@Override
	public void onRefresh(){
		statusesLoaded=false;
		tagsLoaded=false;
		accountsLoaded=false;
		super.onRefresh();
	}

	private void onOneApiRequestCompleted(){
		if(getActivity()==null)
			return;
		if(tagsLoaded && statusesLoaded && accountsLoaded){
			onDataLoaded(buildFeaturedResults(pinnedStatuses, featuredTags, endorsedAccounts), false);
		}
	}

	static List<Account> fallbackEndorsedAccountsOnError(){
		return Collections.emptyList();
	}

	static ArrayList<SearchResult> buildFeaturedResults(List<Status> pinnedStatuses, List<Hashtag> featuredTags, List<Account> endorsedAccounts){
		ArrayList<SearchResult> results=new ArrayList<>();
		if(pinnedStatuses!=null){
			for(int i=0;i<Math.min(2, pinnedStatuses.size());i++){
				SearchResult res=new SearchResult(pinnedStatuses.get(i));
				res.firstInSection=(i==0);
				results.add(res);
			}
		}
		if(featuredTags!=null){
			for(int i=0;i<Math.min(5, featuredTags.size());i++){
				SearchResult res=new SearchResult(featuredTags.get(i));
				res.firstInSection=(i==0);
				results.add(res);
			}
		}
		if(endorsedAccounts!=null){
			for(int i=0;i<Math.min(5, endorsedAccounts.size());i++){
				SearchResult res=new SearchResult(endorsedAccounts.get(i));
				res.firstInSection=(i==0);
				results.add(res);
			}
		}
		return results;
	}

	protected SearchResult getResultByID(String id){
		for(SearchResult s:data){
			if(s.id.equals(id)){
				return s;
			}
		}
		return null;
	}

	@Override
	protected boolean isSeparablePostItem(StatusDisplayItem item){
		return super.isSeparablePostItem(item) && item.parentID!=null && item.parentID.startsWith("post_");
	}

	@Override
	protected void drawDivider(View child, View bottomSibling, RecyclerView.ViewHolder holder, RecyclerView.ViewHolder siblingHolder, RecyclerView parent, Canvas c, Paint paint){
		if(holder instanceof FooterStatusDisplayItem.Holder && siblingHolder instanceof StatusDisplayItem.Holder<?> sdi && sdi.getItemID().startsWith("post_")){
			super.drawDivider(child, bottomSibling, holder, siblingHolder, parent, c, paint);
		}
	}

	private void showAllPinnedPosts(){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("profileAccount", Parcels.wrap(profileAccount));
		Nav.go(getActivity(), PinnedPostsListFragment.class, args);
	}

	private void showAllFeaturedHashtags(){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("profileAccount", Parcels.wrap(profileAccount));
		ArrayList<Parcelable> tags=featuredTags.stream().map(Parcels::wrap).collect(Collectors.toCollection(ArrayList::new));
		args.putParcelableArrayList("hashtags", tags);
		Nav.go(getActivity(), FeaturedHashtagsListFragment.class, args);
	}

	private void showAllEndorsedAccounts(){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("targetAccount", Parcels.wrap(profileAccount));
		Nav.go(getActivity(), EndorsedAccountsListFragment.class, args);
	}

	// MOSHIDON: FIXME: this should be doing something
	@Override
	public Uri getWebUri(Uri.Builder base){
		return null;
	}
}
