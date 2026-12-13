package org.joinmastodon.android.ui.displayitems;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.ui.OutlineProviders;

import java.util.ArrayList;
import java.util.List;

import androidx.annotation.Nullable;
import me.grishka.appkit.imageloader.ImageLoaderViewHolder;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

/**
 * Header row at the top of each Top Links card showing overlapping avatars of the
 * people who shared the link (with crisp surface cutout rings), a summary line, and
 * a trailing count pill when 2+ people shared it.
 */
public class TopLinkHeaderStatusDisplayItem extends StatusDisplayItem{
	public final CharSequence summary;
	public final int sharerCount;
	@Nullable
	public final CharSequence countPillText;
	private final List<ImageLoaderRequest> avatarRequests=new ArrayList<>(3);

	public TopLinkHeaderStatusDisplayItem(
			String parentID,
			Callbacks callbacks,
			Context context,
			List<Account> sharers,
			CharSequence summary,
			int sharerCount,
			@Nullable CharSequence countPillText){
		super(parentID, callbacks, context);
		this.summary=summary;
		this.sharerCount=sharerCount;
		this.countPillText=countPillText;
		int max=Math.min(3, sharers.size());
		int sizePx=V.dp(22);
		for(int i=0;i<max;i++){
			Account a=sharers.get(i);
			String url=a!=null ? (GlobalUserPreferences.playGifs ? a.avatar : a.avatarStatic) : null;
			if(TextUtils.isEmpty(url) && a!=null)
				url=a.avatar;
			avatarRequests.add(TextUtils.isEmpty(url) ? null : new UrlImageLoaderRequest(url, sizePx, sizePx));
		}
	}

	@Override
	public Type getType(){
		return Type.TOP_LINK_HEADER;
	}

	@Override
	public int getImageCount(){
		return avatarRequests.size();
	}

	@Override
	public ImageLoaderRequest getImageRequest(int index){
		if(index<0 || index>=avatarRequests.size())
			return null;
		return avatarRequests.get(index);
	}

	public static class Holder extends StatusDisplayItem.Holder<TopLinkHeaderStatusDisplayItem> implements ImageLoaderViewHolder{
		private final View[] avatarWraps;
		private final ImageView[] avatars;
		private final View avatarsContainer;
		private final TextView summary;
		private final TextView countPill;

		public Holder(Context context, ViewGroup parent){
			super(context, R.layout.display_item_top_link_header, parent);
			avatarsContainer=findViewById(R.id.avatars);
			avatarWraps=new View[]{
					findViewById(R.id.avatar_wrap1),
					findViewById(R.id.avatar_wrap2),
					findViewById(R.id.avatar_wrap3)
			};
			avatars=new ImageView[]{
					findViewById(R.id.avatar1),
					findViewById(R.id.avatar2),
					findViewById(R.id.avatar3)
			};
			for(ImageView iv:avatars){
				iv.setOutlineProvider(OutlineProviders.OVAL);
				iv.setClipToOutline(true);
			}
			summary=findViewById(R.id.summary);
			countPill=findViewById(R.id.count_pill);
		}

		@Override
		public void onBind(TopLinkHeaderStatusDisplayItem item){
			int avatarSlots=Math.min(avatars.length, item.avatarRequests.size());
			avatarsContainer.setVisibility(avatarSlots>0 ? View.VISIBLE : View.GONE);
			for(int i=0;i<avatars.length;i++){
				avatars[i].setImageDrawable(null);
				avatarWraps[i].setVisibility(i<avatarSlots ? View.VISIBLE : View.GONE);
			}
			summary.setText(item.summary);
			if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.P)
				summary.setAccessibilityHeading(true);
			if(item.sharerCount>=2 && !TextUtils.isEmpty(item.countPillText)){
				countPill.setVisibility(View.VISIBLE);
				countPill.setText(item.countPillText);
			}else{
				countPill.setVisibility(View.GONE);
			}
		}

		@Override
		public void setImage(int index, Drawable image){
			if(index>=0 && index<avatars.length)
				avatars[index].setImageDrawable(image);
		}

		@Override
		public void clearImage(int index){
			setImage(index, null);
		}

		@Override
		public boolean isEnabled(){
			return false;
		}
	}
}
