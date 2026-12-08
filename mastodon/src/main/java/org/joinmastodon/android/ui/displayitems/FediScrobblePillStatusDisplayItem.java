package org.joinmastodon.android.ui.displayitems;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.FediScrobbleClient;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.utils.UiUtils;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.imageloader.ViewImageLoader;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

/**
 * MAMMUT: Post-time FediScrobble listening pill ("Listening to: Artist — Track").
 *
 * Fragment-free display item placed at the bottom of {@code contentItems} so it
 * automatically hides behind collapsed Content Warnings and Filter Spoilers, and
 * collapses to 0px height when no track was playing within ±5 minutes of the post.
 */
public class FediScrobblePillStatusDisplayItem extends StatusDisplayItem{
	/** Leading inset override for hosts without an avatar column (e.g. Catch up cards). */
	public int leadingInsetPx=-1;
	public final String accountID;
	public final FediScrobbleClient.ProfileTarget target;

	private boolean resolved;
	@Nullable
	private FediScrobbleClient.ListeningTrackResult resolvedTrack;

	public FediScrobblePillStatusDisplayItem(String parentID, Callbacks callbacks, Context context, Status status, String accountID, FediScrobbleClient.ProfileTarget target){
		super(parentID, callbacks, context);
		this.status=status;
		this.accountID=accountID;
		this.target=target;
	}

	@Override
	public Type getType(){
		return Type.FEDISCROBBLE_PILL;
	}

	public boolean isVisible(){
		return resolved && resolvedTrack!=null && resolvedTrack.matched && FediScrobbleClient.isStatusEligibleForPostPill(status);
	}

	public static class Holder extends StatusDisplayItem.Holder<FediScrobblePillStatusDisplayItem>{
		private final View pillView;
		private final ImageView cover;
		private final TextView label;
		@Nullable
		private FediScrobbleClient.CallHandle activeCall;
		private int bindGen;

		public Holder(Activity activity, ViewGroup parent){
			super(activity, R.layout.display_item_fediscrobble_pill, parent);
			pillView=findViewById(R.id.fediscrobble_post_pill);
			cover=findViewById(R.id.fediscrobble_post_cover);
			label=findViewById(R.id.fediscrobble_post_label);
			cover.setOutlineProvider(OutlineProviders.OVAL);
			cover.setClipToOutline(true);
		}

		@Override
		public void onBind(FediScrobblePillStatusDisplayItem item){
			if(activeCall!=null){
				activeCall.cancel();
				activeCall=null;
			}
			final int gen=++bindGen;

			if(!FediScrobbleClient.isStatusEligibleForPostPill(item.status)){
				hidePill(item);
				return;
			}

			if(!GlobalUserPreferences.fediScrobbleFollowingOnly){
				bindOrFetch(item, gen);
			}else{
				hidePill(item);
				FediScrobbleClient.checkIsFollowing(item.accountID, item.status.account.id, allowed->{
					if(Holder.this.item!=item || bindGen!=gen || !allowed){
						hidePill(item);
						return;
					}
					bindOrFetch(item, gen);
				});
			}
		}

		private void bindOrFetch(FediScrobblePillStatusDisplayItem item, int gen){
			FediScrobbleClient.AtCacheLookup cached=FediScrobbleClient.getCachedListeningAt(item.target, item.status.createdAt);
			if(cached.hit){
				boolean wasVisible=item.isVisible();
				item.resolved=true;
				item.resolvedTrack=cached.track;
				applyTrackOrHide(item, cached.track, gen);
				notifyDecorationsIfNeeded(wasVisible, item.isVisible());
			}else{
				hidePill(item);
				startFetch(item, gen);
			}
		}

		private void startFetch(FediScrobblePillStatusDisplayItem item, int gen){
			activeCall=FediScrobbleClient.fetchListeningAt(item.target, item.status.createdAt, new Callback<>(){
				@Override
				public void onSuccess(FediScrobbleClient.ListeningTrackResult result){
					if(Holder.this.item!=item || bindGen!=gen)
						return;
					boolean wasVisible=item.isVisible();
					item.resolved=true;
					item.resolvedTrack=result;
					applyTrackOrHide(item, result, gen);
					notifyDecorationsIfNeeded(wasVisible, item.isVisible());
				}

				@Override
				public void onError(ErrorResponse error){
					if(Holder.this.item!=item || bindGen!=gen)
						return;
					boolean wasVisible=item.isVisible();
					item.resolved=true;
					item.resolvedTrack=null;
					hidePill(item);
					notifyDecorationsIfNeeded(wasVisible, false);
				}
			});
		}

		private void applyFallbackCoverIcon(int tintColor){
			cover.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
			cover.setImageResource(R.drawable.ic_fluent_music_note_2_24_regular);
			cover.setImageTintList(ColorStateList.valueOf(tintColor));
		}

		private void applyTrackOrHide(FediScrobblePillStatusDisplayItem item, @Nullable FediScrobbleClient.ListeningTrackResult track, int gen){
			if(track==null || !track.matched){
				hidePill(item);
				return;
			}
			Context ctx=itemView.getContext();
			int leading=item.leadingInsetPx>=0 ? item.leadingInsetPx : V.dp(item.fullWidth ? 16 : 64);
			int topPad;
			if(item.status.quote!=null){
				topPad=V.dp(4);
			}else if((item.status.mediaAttachments!=null && !item.status.mediaAttachments.isEmpty())
					|| item.status.card!=null
					|| item.status.poll!=null){
				topPad=V.dp(10);
			}else{
				// TextStatusDisplayItem already carries 8dp bottom padding; 8 + 6 = 14dp gap
				topPad=V.dp(6);
			}
			itemView.setPaddingRelative(leading, topPad, V.dp(16), V.dp(6));

			int mutedColor=UiUtils.getThemeColor(ctx, R.attr.colorM3OnSurfaceVariant);
			int primaryColor=UiUtils.getThemeColor(ctx, R.attr.colorM3Primary);
			String prefix=ctx.getString(R.string.mo_fediscrobble_listening_to_prefix)+" ";

			SpannableStringBuilder ssb=new SpannableStringBuilder();
			ssb.append(prefix);
			ssb.setSpan(new ForegroundColorSpan(mutedColor), 0, prefix.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

			int artistStart=ssb.length();
			ssb.append(track.artist);
			ssb.setSpan(new StyleSpan(Typeface.BOLD), artistStart, ssb.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

			int sepStart=ssb.length();
			ssb.append(" — ");
			ssb.setSpan(new ForegroundColorSpan(mutedColor), sepStart, ssb.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

			ssb.append(track.track);
			label.setText(ssb);

			applyFallbackCoverIcon(primaryColor);
			if(GlobalUserPreferences.fediScrobbleShowArtwork && !TextUtils.isEmpty(track.coverUrl)){
				ViewImageLoader.load(new ViewImageLoader.Target(){
					@Override
					public void setImageDrawable(Drawable d){
						if(Holder.this.item!=item || bindGen!=gen)
							return;
						if(d!=null){
							cover.setImageTintList(null);
							cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
							cover.setImageDrawable(d);
						}else{
							applyFallbackCoverIcon(primaryColor);
						}
					}

					@Override
					public View getView(){
						return cover;
					}
				}, null, new UrlImageLoaderRequest(track.coverUrl, V.dp(36), V.dp(36)), false, true);
			}

			pillView.setOnClickListener(v->{
				if(!TextUtils.isEmpty(track.url)){
					UiUtils.openURL(v.getContext(), item.accountID, track.url, null);
				}
			});
			pillView.setVisibility(View.VISIBLE);
		}

		private void hidePill(@Nullable FediScrobblePillStatusDisplayItem item){
			cover.setImageDrawable(null);
			pillView.setOnClickListener(null);
			pillView.setVisibility(View.GONE);
			itemView.setPaddingRelative(0, 0, 0, 0);
		}

		private void notifyDecorationsIfNeeded(boolean wasVisible, boolean nowVisible){
			if(wasVisible==nowVisible)
				return;
			if(itemView.getParent() instanceof RecyclerView rv){
				if(rv.isComputingLayout())
					rv.post(rv::invalidateItemDecorations);
				else
					rv.invalidateItemDecorations();
			}
		}
	}
}
