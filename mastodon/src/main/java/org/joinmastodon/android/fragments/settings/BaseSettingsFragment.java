package org.joinmastodon.android.fragments.settings;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;

import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.R;
import org.joinmastodon.android.fragments.MastodonRecyclerFragment;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.ui.BetterItemAnimator;
import org.joinmastodon.android.ui.DividerItemDecoration;
import org.joinmastodon.android.ui.adapters.GenericListItemsAdapter;
import org.joinmastodon.android.ui.utils.SystemUiCompat;
import org.joinmastodon.android.ui.viewholders.ListItemViewHolder;
import org.joinmastodon.android.ui.viewholders.SimpleListItemViewHolder;

import androidx.recyclerview.widget.RecyclerView;

public abstract class BaseSettingsFragment<T> extends MastodonRecyclerFragment<ListItem<T>>{
	protected GenericListItemsAdapter<T> itemsAdapter;
	protected String accountID;
	private ImageView themeTransitionWindowView;

	public BaseSettingsFragment(){
		super(20);
	}

	public BaseSettingsFragment(int perPage){
		super(perPage);
	}

	public BaseSettingsFragment(int layout, int perPage){
		super(layout, perPage);
	}

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setRetainInstance(true);
		accountID=getArguments().getString("account");
		setRefreshEnabled(false);
	}

	@Override
	protected RecyclerView.Adapter<?> getAdapter(){
		return itemsAdapter=new GenericListItemsAdapter<T>(imgLoader, data);
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		// MAMMUT: keep settings rows clipped above the navigation/gesture bar inset on edge-to-edge (API 35/36).
		list.setClipToPadding(true);
		list.addItemDecoration(new DividerItemDecoration(getActivity(), R.attr.colorM3OutlineVariant, 1, 0, 0, vh->vh instanceof SimpleListItemViewHolder ivh && ivh.getItem().dividerAfter));
		list.setItemAnimator(new BetterItemAnimator());
	}

	protected int indexOfItemsAdapter(){
		return 0;
	}

	protected void toggleCheckableItem(ListItem<?> item){
		if(item instanceof CheckableListItem<?> checkable)
			checkable.toggle();
		rebindItem(item);
	}

	protected void rebindItem(ListItem<?> item){
		if(list==null)
			return;
		if(list.findViewHolderForAdapterPosition(indexOfItemsAdapter()+data.indexOf(item)) instanceof ListItemViewHolder<?> holder){
			holder.rebind();
		}
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		removeThemeTransitionView(activity);
	}

	@Override
	public void onDestroy(){
		removeThemeTransitionView(getActivity());
		super.onDestroy();
	}

	private void removeThemeTransitionView(Activity activity){
		if(themeTransitionWindowView!=null){
			WindowManager wm=activity!=null
					? activity.getSystemService(WindowManager.class)
					: MastodonApp.context.getSystemService(WindowManager.class);
			if(wm!=null){
				try{
					wm.removeView(themeTransitionWindowView);
				}catch(IllegalArgumentException ignored){}
			}
			themeTransitionWindowView=null;
		}
	}

	protected void restartActivityToApplyNewTheme(){
		Activity activity=getActivity();
		if(activity==null)
			return;
		// Calling activity.recreate() causes a black screen for like half a second.
		// So, let's take a screenshot and overlay it on top to create the illusion of a smoother transition.
		// As a bonus, we can fade it out to make it even smoother.
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.N && Build.VERSION.SDK_INT<Build.VERSION_CODES.S){
			View activityDecorView=activity.getWindow().getDecorView();
			if(activityDecorView.getWidth()>0 && activityDecorView.getHeight()>0){
				Bitmap bitmap=Bitmap.createBitmap(activityDecorView.getWidth(), activityDecorView.getHeight(), Bitmap.Config.ARGB_8888);
				activityDecorView.draw(new Canvas(bitmap));
				themeTransitionWindowView=new ImageView(MastodonApp.context);
				themeTransitionWindowView.setImageBitmap(bitmap);
				WindowManager.LayoutParams lp=new WindowManager.LayoutParams(WindowManager.LayoutParams.TYPE_APPLICATION);
				lp.flags=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE |
						WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS;
				SystemUiCompat.configureThemeTransitionOverlay(activity, themeTransitionWindowView, lp);
				lp.width=lp.height=WindowManager.LayoutParams.MATCH_PARENT;
				lp.token=activity.getWindow().getAttributes().token;
				lp.windowAnimations=R.style.window_fade_out;
				WindowManager wm=MastodonApp.context.getSystemService(WindowManager.class);
				if(wm!=null)
					wm.addView(themeTransitionWindowView, lp);
			}
		}
		activity.recreate();
	}

	@Override
	public void onApplyWindowInsets(WindowInsets insets){
		int bottomInset=0;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			bottomInset=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).bottom;
		}else if(Build.VERSION.SDK_INT>=29 && insets.getTappableElementInsets().bottom==0){
			bottomInset=insets.getSystemWindowInsetBottom();
		}
		if(bottomInset>0){
			list.setPadding(0, 0, 0, bottomInset);
			emptyView.setPadding(0, 0, 0, bottomInset);
			progress.setPadding(0, 0, 0, bottomInset);
			insets=insets.inset(0, 0, 0, bottomInset);
		}else{
			list.setPadding(0, 0, 0, 0);
			emptyView.setPadding(0, 0, 0, 0);
			progress.setPadding(0, 0, 0, 0);
		}
		super.onApplyWindowInsets(insets);
	}
}
