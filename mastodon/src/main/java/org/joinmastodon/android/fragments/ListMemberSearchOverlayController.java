package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

import org.joinmastodon.android.R;
import org.joinmastodon.android.fragments.account_list.AddNewListMembersFragment;
import org.joinmastodon.android.model.FollowList;
import org.parceler.Parcels;

import java.util.function.Consumer;

import me.grishka.appkit.fragments.AppKitFragment;
import me.grishka.appkit.utils.CubicBezierInterpolator;
import me.grishka.appkit.utils.V;
import me.grishka.appkit.views.FragmentRootLinearLayout;

class ListMemberSearchOverlayController{
	private final AppKitFragment host;
	private final Consumer<Runnable> addBackCallback;
	private final Consumer<Runnable> removeBackCallback;
	private final OverlayState state=new OverlayState();
	private FragmentRootLinearLayout rootView;
	private FrameLayout fragmentContentWrap;
	private FrameLayout searchFragmentContainer;
	private AddNewListMembersFragment searchFragment;
	private WindowInsets lastInsets;
	private boolean dismissingSearchFragment;
	private final Runnable searchFragmentDismisser=this::dismissSearchFragment;

	ListMemberSearchOverlayController(AppKitFragment host, Consumer<Runnable> addBackCallback, Consumer<Runnable> removeBackCallback){
		this.host=host;
		this.addBackCallback=addBackCallback;
		this.removeBackCallback=removeBackCallback;
	}

	View wrapRootView(View view){
		FrameLayout wrapper=new FrameLayout(host.getActivity());
		wrapper.addView(view);
		rootView=(FragmentRootLinearLayout) view;
		fragmentContentWrap=wrapper;
		return wrapper;
	}

	FragmentRootLinearLayout getRootView(){
		return rootView;
	}

	void onApplyWindowInsets(WindowInsets insets){
		lastInsets=insets;
		if(searchFragment!=null)
			searchFragment.onApplyWindowInsets(insets);
	}

	void open(String accountID, FollowList followList, AddNewListMembersFragment.Listener listener){
		if(searchFragmentContainer!=null)
			return;
		state.open(()->{
			searchFragmentContainer=new FrameLayout(host.getActivity());
			searchFragmentContainer.setId(R.id.search_fragment);
			fragmentContentWrap.addView(searchFragmentContainer);

			Bundle args=new Bundle();
			args.putString("account", accountID);
			args.putParcelable("list", Parcels.wrap(followList));
			args.putBoolean("_can_go_back", true);
			searchFragment=new AddNewListMembersFragment(listener);
			searchFragment.setArguments(args);
			host.getChildFragmentManager().beginTransaction().add(R.id.search_fragment, searchFragment).commit();
			host.getChildFragmentManager().executePendingTransactions();
			if(lastInsets!=null)
				searchFragment.onApplyWindowInsets(lastInsets);
			searchFragmentContainer.setTranslationX(V.dp(100));
			searchFragmentContainer.setAlpha(0f);
			searchFragmentContainer.animate().translationX(0).alpha(1).setDuration(300).withLayer().setInterpolator(CubicBezierInterpolator.DEFAULT).withEndAction(()->{
				rootView.setVisibility(View.GONE);
			}).start();
		}, ()->addBackCallback.accept(searchFragmentDismisser));
	}

	void dismissSearchFragment(){
		if(searchFragment==null || dismissingSearchFragment)
			return;
		state.dismiss(()->removeBackCallback.accept(searchFragmentDismisser), ()->{
			dismissingSearchFragment=true;
			rootView.setVisibility(View.VISIBLE);
			searchFragmentContainer.animate().translationX(V.dp(100)).alpha(0).setDuration(200).withLayer().setInterpolator(CubicBezierInterpolator.DEFAULT).withEndAction(()->state.finishDismiss(()->{
				host.getChildFragmentManager().beginTransaction().remove(searchFragment).commit();
				host.getChildFragmentManager().executePendingTransactions();
				fragmentContentWrap.removeView(searchFragmentContainer);
				searchFragmentContainer=null;
				searchFragment=null;
				dismissingSearchFragment=false;
			})).start();
			Activity activity=host.getActivity();
			if(activity!=null){
				InputMethodManager imm=activity.getSystemService(InputMethodManager.class);
				if(imm!=null)
					imm.hideSoftInputFromWindow(rootView.getWindowToken(), 0);
			}
		});
	}

	void setStatusBarColor(int color){
		rootView.setStatusBarColor(color);
	}

	void setNavigationBarColor(int color){
		rootView.setNavigationBarColor(color);
	}

	static final class OverlayState{
		private boolean containerAttached;
		private boolean dismissing;
		private boolean backCallbackRegistered;

		boolean open(Runnable onAttach, Runnable onRegisterBackCallback){
			if(containerAttached)
				return false;
			containerAttached=true;
			onAttach.run();
			backCallbackRegistered=true;
			onRegisterBackCallback.run();
			return true;
		}

		boolean dismiss(Runnable onRemoveBackCallback, Runnable onStartDismissAnimation){
			if(!containerAttached || dismissing)
				return false;
			dismissing=true;
			if(backCallbackRegistered){
				backCallbackRegistered=false;
				onRemoveBackCallback.run();
			}
			onStartDismissAnimation.run();
			return true;
		}

		void finishDismiss(Runnable onCleanup){
			if(!containerAttached && !dismissing)
				return;
			onCleanup.run();
			containerAttached=false;
			dismissing=false;
		}

		boolean isOpen(){
			return containerAttached;
		}

		boolean isDismissing(){
			return dismissing;
		}

		boolean isBackCallbackRegistered(){
			return backCallbackRegistered;
		}
	}
}
