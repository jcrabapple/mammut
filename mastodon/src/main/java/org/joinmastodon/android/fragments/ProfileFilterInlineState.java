package org.joinmastodon.android.fragments;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.joinmastodon.android.R;
import org.joinmastodon.android.ui.utils.HideableSingleViewRecyclerAdapter;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.utils.V;

class ProfileFilterInlineState<F>{
	private F currentFilter;
	private boolean loadingVisible;
	private boolean emptyVisible;
	@Nullable
	private String nextPageMaxID;

	ProfileFilterInlineState(F initialFilter){
		this.currentFilter=initialFilter;
	}

	F getCurrentFilter(){
		return currentFilter;
	}

	boolean isLoadingVisible(){
		return loadingVisible;
	}

	boolean isEmptyVisible(){
		return emptyVisible;
	}

	@Nullable
	String getNextPageMaxID(){
		return nextPageMaxID;
	}

	void setNextPageMaxID(@Nullable String nextPageMaxID){
		this.nextPageMaxID=nextPageMaxID;
	}

	boolean selectFilter(F newFilter){
		if(newFilter==currentFilter)
			return false;
		currentFilter=newFilter;
		nextPageMaxID=null;
		emptyVisible=false;
		loadingVisible=true;
		return true;
	}

	void onDataLoaded(boolean displayItemsEmpty, boolean rawPageEmpty, boolean more){
		loadingVisible=false;
		boolean autoPagingPending=displayItemsEmpty && !rawPageEmpty && more;
		emptyVisible=displayItemsEmpty && !autoPagingPending;
	}

	void onError(){
		loadingVisible=false;
		emptyVisible=false;
	}

	void onItemsPrepended(boolean displayItemsEmpty){
		if(!displayItemsEmpty)
			emptyVisible=false;
	}

	static HideableSingleViewRecyclerAdapter createInlineLoadingAdapter(Context context){
		FrameLayout progressContainer=new FrameLayout(context);
		int pad=V.dp(32);
		progressContainer.setPadding(0, pad, 0, pad);
		progressContainer.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		ProgressBar progress=new ProgressBar(context);
		progressContainer.addView(progress, new FrameLayout.LayoutParams(V.dp(48), V.dp(48), Gravity.CENTER));
		HideableSingleViewRecyclerAdapter adapter=new HideableSingleViewRecyclerAdapter(progressContainer);
		adapter.setVisible(false);
		return adapter;
	}

	static HideableSingleViewRecyclerAdapter createInlineEmptyAdapter(Context context){
		TextView emptyView=new TextView(context);
		emptyView.setTextAppearance(R.style.empty_text);
		emptyView.setText(R.string.empty_list);
		emptyView.setGravity(Gravity.CENTER);
		int pad=V.dp(32);
		emptyView.setPadding(pad, pad, pad, pad);
		emptyView.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		HideableSingleViewRecyclerAdapter adapter=new HideableSingleViewRecyclerAdapter(emptyView);
		adapter.setVisible(false);
		return adapter;
	}
}
