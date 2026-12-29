package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.content.res.TypedArray;import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.SpannableStringBuilder;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonErrorResponse;
import org.joinmastodon.android.api.requests.filters.CreateFilter;
import org.joinmastodon.android.api.requests.filters.DeleteFilter;
import org.joinmastodon.android.api.requests.filters.GetFilters;
import org.joinmastodon.android.api.requests.tags.GetTag;
import org.joinmastodon.android.api.requests.tags.SetTagFollowed;
import org.joinmastodon.android.api.requests.timelines.GetHashtagTimeline;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Filter;
import org.joinmastodon.android.model.FilterAction;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.FilterKeyword;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.TimelineDefinition;
import org.joinmastodon.android.ui.Snackbar;
import org.joinmastodon.android.ui.sheets.MuteHashtagConfirmationSheet;
import org.joinmastodon.android.ui.text.SpacerSpan;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.views.ProgressBarButton;
import org.joinmastodon.android.utils.BundleIntentCompat;
import org.parceler.Parcels;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.api.SimpleCallback;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.SingleViewRecyclerAdapter;
import me.grishka.appkit.utils.V;

public class HashtagTimelineFragment extends PinnableStatusListFragment {
	private Hashtag hashtag;
	private String hashtagName;
	private TextView headerTitle, headerSubtitle;
	private ProgressBarButton followButton;
	private Button retryButton;
	private ProgressBar followProgress;
	private MenuItem followMenuItem, muteMenuItem;
	private boolean followRequestRunning;
	private boolean tagRequestRunning;
	private boolean tagLoadFailed;
	private APIRequest<?> tagRequest, followRequest, filtersRequest;
	private boolean toolbarContentVisible;
	private String maxID;

	@Override
	public void onDestroy(){
		if(tagRequest!=null){
			tagRequest.cancel();
			tagRequest=null;
		}
		if(followRequest!=null){
			followRequest.cancel();
			followRequest=null;
		}
		if(filtersRequest!=null){
			filtersRequest.cancel();
			filtersRequest=null;
		}
		super.onDestroy();
	}

	enum HeaderState{
		LOADED,
		LOADING,
		ERROR
	}

	static HeaderState resolveHeaderState(boolean hasHashtag, boolean tagRequestRunning, boolean tagLoadFailed){
		if(hasHashtag)
			return HeaderState.LOADED;
		if(tagLoadFailed && !tagRequestRunning)
			return HeaderState.ERROR;
		return HeaderState.LOADING;
	}

	static float computeToolbarTitleAlpha(int firstChildPos, int topChildTop, int headerTitleHeight){
		if(firstChildPos>0)
			return 1f;
		if(headerTitleHeight<=0)
			return 0f;
		return Math.max(0f, Math.min(1f, -topChildTop/(float) headerTitleHeight));
	}

	// MAMMUT: phase 2 port from upstream master — hashtag muting is implemented as a client-side filter
	private Optional<Filter> filter=Optional.empty();

	// MOSHIDON
	@Override
	protected boolean wantsComposeButton() {
		return true;
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		if(getArguments().containsKey("hashtag")){
			hashtag=Parcels.unwrap(BundleIntentCompat.getParcelable(getArguments(), "hashtag", Parcelable.class));
			hashtagName=hashtag.name;
		}else{
			hashtagName=getArguments().getString("hashtagName");
		}
		setTitle('#'+hashtagName);
		setHasOptionsMenu(true);
	}

	@Override
	protected void doLoadData(int offset, int count){
		currentRequest=new GetHashtagTimeline(hashtagName, offset==0 ? null : maxID, null, count)
				.setCallback(new SimpleCallback<>(this){
					@Override
					public void onSuccess(List<Status> result){
						boolean hasMore=!result.isEmpty();
						if(hasMore)
							maxID=result.get(result.size()-1).id;
						AccountSessionManager.get(accountID).filterStatuses(result, FilterContext.PUBLIC);
						onDataLoaded(result, hasMore);
					}
				})
				.exec(accountID);
	}

	@Override
	protected void onShown(){
		super.onShown();
		if(!getArguments().getBoolean("noAutoLoad") && !loaded && !dataLoading)
			loadData();
	}

	@Override
	public void loadData(){
		reloadTag();
		super.loadData();
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		fab=view.findViewById(R.id.fab);
		fab.setOnClickListener(this::onFabClick);

		// MOSHIDON:
		if(getParentFragment() instanceof HomeTabFragment) return;

		list.addOnScrollListener(new RecyclerView.OnScrollListener(){
			@Override
			public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy){
				View topChild=recyclerView.getChildAt(0);
				if(topChild==null)
					return;
				int firstChildPos=recyclerView.getChildAdapterPosition(topChild);
				int headerHeight=headerTitle!=null ? headerTitle.getHeight() : 0;
				float newAlpha=computeToolbarTitleAlpha(firstChildPos, topChild.getTop(), headerHeight);

				if(toolbarTitleView!=null)
					toolbarTitleView.setAlpha(newAlpha);

				boolean newToolbarVisibility=newAlpha>0.5f;
				if(newToolbarVisibility!=toolbarContentVisible){
					toolbarContentVisible=newToolbarVisibility;
					if(followMenuItem!=null)
						followMenuItem.setVisible(toolbarContentVisible);
				}
			}
		});
	}

	// MOSHIDON:
	@Override
	public void onFabClick(View v){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putString("prefilledText", '#'+hashtagName+' ');
		Nav.go(getActivity(), ComposeFragment.class, args);
	}

	@Override
	protected void onSetFabBottomInset(int inset){
		((ViewGroup.MarginLayoutParams) fab.getLayoutParams()).bottomMargin=V.dp(16)+inset;
	}

	@Override
	protected RecyclerView.Adapter getAdapter(){
		View header=getActivity().getLayoutInflater().inflate(R.layout.header_hashtag_timeline, list, false);
		headerTitle=header.findViewById(R.id.title);
		headerSubtitle=header.findViewById(R.id.subtitle);
		followButton=header.findViewById(R.id.profile_action_btn);
		retryButton=header.findViewById(R.id.retry_btn);
		followProgress=header.findViewById(R.id.action_progress);

		headerTitle.setText("#"+hashtagName);
		followButton.setVisibility(View.GONE);
		followButton.setOnClickListener(v->{
			if(hashtag==null)
				return;
			setFollowed(!hashtag.following);
		});
		retryButton.setVisibility(View.GONE);
		retryButton.setOnClickListener(v->reloadTag(false));
		updateHeader();

		MergeRecyclerAdapter mergeAdapter=new MergeRecyclerAdapter();

		// MOSHIDON: so the fragment can integrate nicely in the HomeTabFragment
		if(!(getParentFragment() instanceof HomeTabFragment)){
			mergeAdapter.addAdapter(new SingleViewRecyclerAdapter(header));
		}

		mergeAdapter.addAdapter(super.getAdapter());
		return mergeAdapter;
	}

	@Override
	public int getMainAdapterOffset(){
		return super.getMainAdapterOffset();
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		inflater.inflate(R.menu.hashtag_timeline, menu);
		super.onCreateOptionsMenu(menu, inflater);

		followMenuItem=menu.findItem(R.id.follow);
		if(followMenuItem!=null){
			updateFollowMenuItem(false);
			followMenuItem.setVisible(toolbarContentVisible);
		}

		// MAMMUT: phase 2 port from upstream master
		muteMenuItem=menu.findItem(R.id.mute);
		if(muteMenuItem!=null){
			updateMuteState(filter.isPresent(), false);
			muteMenuItem.setVisible(true);
		}

		UiUtils.enableOptionsMenuIcons(getContext(), menu, R.id.pin);

		if(filtersRequest!=null)
			filtersRequest.cancel();
		filtersRequest=new GetFilters().setCallback(new Callback<>(){
			@Override
			public void onSuccess(List<Filter> filters){
				filtersRequest=null;
				if(getActivity()==null) return;
				// MAMMUT: hashtags are muted via a whole-word filter titled "#name"
				String targetTitle="#"+hashtagName;
				filter=filters.stream().filter(f -> targetTitle.equals(f.title)).findAny();
				updateMuteState(filter.isPresent(), true);
			}

			@Override
			public void onError(ErrorResponse error){
				filtersRequest=null;
				if(getActivity()!=null) error.showToast(getActivity());
			}
		}).exec(accountID);
	}

	private void updateFollowMenuItem(boolean applyIconInset){
		if(followMenuItem==null || getActivity()==null) return;
		boolean following=hashtag!=null && hashtag.following;
		followMenuItem.setTitle(getString(following ? R.string.unfollow_user : R.string.follow_user, "#"+hashtagName));
		followMenuItem.setIcon(following ? R.drawable.ic_fluent_person_delete_24_filled : R.drawable.ic_fluent_person_add_24_regular);
		if(applyIconInset && getContext()!=null)
			UiUtils.insetPopupMenuIcon(getContext(), followMenuItem);
	}

	// MAMMUT: phase 2 port from upstream master
	private void updateMuteState(boolean newMute, boolean applyIconInset){
		if(muteMenuItem==null || getActivity()==null) return;
		muteMenuItem.setTitle(getString(newMute ? R.string.unmute_user : R.string.mute_user, "#"+hashtagName));
		muteMenuItem.setIcon(newMute ? R.drawable.ic_fluent_speaker_2_24_regular : R.drawable.ic_fluent_speaker_off_24_regular);
		if(applyIconInset && getContext()!=null)
			UiUtils.insetPopupMenuIcon(getContext(), muteMenuItem);
	}

	// MAMMUT: phase 2 port from upstream master
	private void showMuteDialog(boolean currentlyMuted){
		if(currentlyMuted){
			unmuteHashtag();
			return;
		}
		if(getContext()==null) return;
		Hashtag sheetTag=hashtag;
		if(sheetTag==null){
			// entered via hashtag name only; the sheet only needs the name
			sheetTag=new Hashtag();
			sheetTag.name=hashtagName;
		}

		// pass references, so they can be changed inside the confirmation sheet
		AtomicReference<Duration> muteDuration=new AtomicReference<>(Duration.ZERO);
		new MuteHashtagConfirmationSheet(getContext(), null, muteDuration, sheetTag, (onSuccess, onError)->{
			FilterKeyword hashtagFilter=new FilterKeyword();
			hashtagFilter.wholeWord=true;
			hashtagFilter.keyword="#"+hashtagName;
			new CreateFilter("#"+hashtagName, EnumSet.of(FilterContext.HOME), FilterAction.HIDE, (int) muteDuration.get().getSeconds(), List.of(hashtagFilter)).setCallback(new Callback<>(){
				@Override
				public void onSuccess(Filter result){
					filter=Optional.of(result);
					if(getActivity()!=null)
						updateMuteState(true, true);
					onSuccess.run();
				}

				@Override
				public void onError(ErrorResponse error){
					if(getActivity()!=null)
						error.showToast(getActivity());
					onError.run();
				}
			}).exec(accountID);
		}).show();
	}

	// MAMMUT: phase 2 port from upstream master
	private void unmuteHashtag(){
		if(filter.isEmpty()) return;
		new DeleteFilter(filter.get().id).setCallback(new Callback<>(){
			@Override
			public void onSuccess(Void result){
				filter=Optional.empty();
				if(getActivity()==null) return;
				updateMuteState(false, true);
				new Snackbar.Builder(getActivity())
						.setText(getActivity().getString(R.string.unmuted_user_x, '#'+hashtagName))
						.show();
			}

			@Override
			public void onError(ErrorResponse error){
				if(getActivity()!=null)
					error.showToast(getActivity());
			}
		}).exec(accountID);
	}

	// MOSHIDON:
	@Override
	protected TimelineDefinition makeTimelineDefinition(){
		return TimelineDefinition.ofHashtag(hashtagName);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		if(super.onOptionsItemSelected(item))
			return true;
		int id=item.getItemId();
		if(id==R.id.mute){
			showMuteDialog(filter.isPresent());
			return true;
		}
		if(id==R.id.follow){
			if(hashtag!=null){
				setFollowed(!hashtag.following);
			}else{
				reloadTag(true);
				if(getContext()!=null){
					Snackbar.showMessage(getContext(), R.string.loading, Snackbar.DURATION_SHORT);
				}
			}
			return true;
		}
		return false;
	}

	@Override
	protected void onUpdateToolbar(){
		super.onUpdateToolbar();
		if(toolbarTitleView!=null)
			toolbarTitleView.setAlpha(toolbarContentVisible ? 1f : 0f);
		if(followMenuItem!=null)
			followMenuItem.setVisible(toolbarContentVisible);
		if(muteMenuItem!=null)
			muteMenuItem.setVisible(true);
	}

	private void updateHeader(){
		if(getActivity()==null || headerSubtitle==null || followButton==null || followProgress==null || retryButton==null)
			return;

		HeaderState state=resolveHeaderState(hashtag!=null, tagRequestRunning, tagLoadFailed);
		if(state==HeaderState.ERROR){
			followButton.setVisibility(View.GONE);
			followProgress.setVisibility(View.GONE);
			retryButton.setVisibility(View.VISIBLE);
			headerSubtitle.setText(R.string.hashtag_load_error);
			return;
		}
		if(state==HeaderState.LOADING){
			followButton.setVisibility(View.GONE);
			retryButton.setVisibility(View.GONE);
			followProgress.setVisibility(tagRequestRunning ? View.VISIBLE : View.GONE);
			headerSubtitle.setText(null);
			return;
		}

		retryButton.setVisibility(View.GONE);
		if(hashtag.history!=null && !hashtag.history.isEmpty()){
			int weekPosts=hashtag.history.stream().mapToInt(h->h.uses).sum();
			int todayPosts=hashtag.history.get(0).uses;
			int numAccounts=hashtag.history.stream().mapToInt(h->h.accounts).sum();
			int hSpace=V.dp(8);
			SpannableStringBuilder ssb=new SpannableStringBuilder();
			ssb.append(getResources().getQuantityString(R.plurals.x_posts, weekPosts, weekPosts));
			ssb.append(" ", new SpacerSpan(hSpace, 0), 0);
			ssb.append('·');
			ssb.append(" ", new SpacerSpan(hSpace, 0), 0);
			ssb.append(getResources().getQuantityString(R.plurals.x_participants, numAccounts, numAccounts));
			ssb.append(" ", new SpacerSpan(hSpace, 0), 0);
			ssb.append('·');
			ssb.append(" ", new SpacerSpan(hSpace, 0), 0);
			ssb.append(getResources().getQuantityString(R.plurals.x_posts_today, todayPosts, todayPosts));
			headerSubtitle.setText(ssb);
		}else{
			headerSubtitle.setText(null);
		}

		int styleRes;
		followButton.setVisibility(View.VISIBLE);
		if(hashtag.following){
			followButton.setText(R.string.button_following);
			styleRes=R.style.Widget_Mastodon_M3_Button_Tonal;
		}else{
			followButton.setText(R.string.button_follow);
			styleRes=R.style.Widget_Mastodon_M3_Button_Filled;
		}
		TypedArray ta=followButton.getContext().obtainStyledAttributes(styleRes, new int[]{android.R.attr.background});
		followButton.setBackground(ta.getDrawable(0));
		ta.recycle();
		ta=followButton.getContext().obtainStyledAttributes(styleRes, new int[]{android.R.attr.textColor});
		followButton.setTextColor(ta.getColorStateList(0));
		followProgress.setIndeterminateTintList(ta.getColorStateList(0));
		ta.recycle();

		followButton.setTextVisible(!followRequestRunning);
		followProgress.setVisibility(followRequestRunning ? View.VISIBLE : View.GONE);
		updateFollowMenuItem(true);
	}

	private void reloadTag(){
		reloadTag(false);
	}

	private void reloadTag(boolean showErrorToast){
		if(tagRequestRunning)
			return;
		tagRequestRunning=true;
		tagLoadFailed=false;
		if(hashtag==null)
			updateHeader();
		tagRequest=new GetTag(hashtagName)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Hashtag result){
						tagRequest=null;
						tagRequestRunning=false;
						tagLoadFailed=false;
						hashtag=result;
						AccountSessionManager.get(accountID).updateFollowedHashtag(result.name, result.following);
						if(getActivity()==null)
							return;
						updateHeader();
					}

					@Override
					public void onError(ErrorResponse error){
						tagRequest=null;
						tagRequestRunning=false;
						if(getActivity()==null)
							return;
						if(hashtag==null){
							tagLoadFailed=true;
							updateHeader();
						}
						if(showErrorToast)
							error.showToast(getActivity());
					}
				})
				.exec(accountID);
	}

	private void setFollowed(boolean followed){
		if(followRequestRunning)
			return;
		followButton.setTextVisible(false);
		followProgress.setVisibility(View.VISIBLE);
		followRequestRunning=true;
		followRequest=new SetTagFollowed(hashtagName, followed)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Hashtag result){
						followRequestRunning=false;
						followRequest=null;
						AccountSessionManager.get(accountID).updateFollowedHashtag(result.name, result.following);
						if(getActivity()==null)
							return;
						hashtag=result;
						updateHeader();
					}

					@Override
					public void onError(ErrorResponse error){
						followRequestRunning=false;
						followRequest=null;
						if(getActivity()==null)
							return;
						if(error instanceof MastodonErrorResponse er && "Duplicate record".equals(er.error)){
							if(hashtag!=null)
								hashtag.following=true;
						}else{
							error.showToast(getActivity());
						}
						updateHeader();
					}
				})
				.exec(accountID);
	}

	public String getHashtagName(){
		return hashtagName;
	}


	// MOSHIDON:
	@Override
	protected FilterContext getFilterContext() {
		return FilterContext.PUBLIC;
	}

	@Override
	public Uri getWebUri(Uri.Builder base) {
		return base.path((isInstanceAkkoma() ? "/tag/" : "/tags/") + hashtagName).build();
	}
}
