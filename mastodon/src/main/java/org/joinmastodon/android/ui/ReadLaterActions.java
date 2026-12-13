package org.joinmastodon.android.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.GlobalUserPreferences.ReadLaterService;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonErrorResponse;
import org.joinmastodon.android.api.ReadLaterClient;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Card;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.utils.UiUtils;

import java.util.List;

import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

/**
 * MAMMUT: Shared UI coordinator for sending external links (plus poster commentary & attribution)
 * to the configured read-later service from Bookmark long-press, link cards, or the post menu.
 */
public final class ReadLaterActions{
	private ReadLaterActions(){}

	/** Human-readable localized service name for UI copy and dialogs. */
	public static String serviceDisplayName(Context context, @Nullable ReadLaterService service){
		if(service==null)
			service=ReadLaterService.OFF;
		int res=switch(service){
			case LINKDING -> R.string.settings_read_later_service_linkding;
			case KARAKEEP -> R.string.settings_read_later_service_karakeep;
			case LINKWARDEN -> R.string.settings_read_later_service_linkwarden;
			case WALLABAG -> R.string.settings_read_later_service_wallabag;
			case RAINDROP -> R.string.settings_read_later_service_raindrop;
			case READWISE -> R.string.settings_read_later_service_readwise;
			case WEBHOOK -> R.string.settings_read_later_service_webhook;
			default -> R.string.settings_read_later_service_off;
		};
		return context.getString(res);
	}

	/** Short summary of what will be sent from {@code status}, used in secondary action sheets. */
	public static String describeStatusTarget(Context context, @Nullable Status status){
		List<ReadLaterClient.LinkCandidate> candidates=ReadLaterClient.extractLinkCandidates(status);
		if(candidates.isEmpty())
			return context.getString(R.string.read_later_post_summary);
		ReadLaterClient.LinkCandidate first=candidates.get(0);
		if(!first.displayHost.isEmpty())
			return first.displayHost;
		return first.url;
	}

	/**
	 * Extract link(s) from {@code status}, prompt if multiple external links exist, and send the
	 * chosen link (or the Mastodon post itself if no external link exists) to read-later.
	 */
	public static void saveFromStatus(
			Context context,
			@Nullable String accountID,
			@Nullable Status status,
			@Nullable Runnable onStateChanged){
		if(context==null || status==null || !ReadLaterClient.isConfigured())
			return;
		List<ReadLaterClient.LinkCandidate> candidates=ReadLaterClient.extractLinkCandidates(status);
		if(candidates.isEmpty()){
			dispatchStatusSave(context, accountID, status, null, onStateChanged);
			return;
		}
		if(candidates.size()==1){
			dispatchStatusSave(context, accountID, status, candidates.get(0), onStateChanged);
			return;
		}

		Activity activity=findAttachedActivity(context);
		if(activity==null){
			dispatchStatusSave(context, accountID, status, candidates.get(0), onStateChanged);
			return;
		}

		String serviceLabel=serviceDisplayName(context, GlobalUserPreferences.readLaterService);
		int count=candidates.size()+1;
		CharSequence[] labels=new CharSequence[count];
		int subColor=UiUtils.getThemeColor(activity, R.attr.colorM3OnSurfaceVariant);
		for(int i=0;i<candidates.size();i++){
			ReadLaterClient.LinkCandidate c=candidates.get(i);
			String primary=!c.title.isEmpty() ? c.title : c.displayHost;
			String secondary=!c.title.isEmpty() ? c.displayHost : c.url;
			labels[i]=formatTwoLineChoice(primary, secondary, subColor);
		}
		labels[candidates.size()]=formatTwoLineChoice(
				activity.getString(R.string.read_later_this_post),
				activity.getString(R.string.read_later_post_summary),
				subColor);

		new M3AlertDialogBuilder(activity)
				.setTitle(activity.getString(R.string.read_later_choose_link_title, serviceLabel))
				.setItems(labels, (dlg, which)->{
					ReadLaterClient.LinkCandidate chosen=which<candidates.size() ? candidates.get(which) : null;
					dispatchStatusSave(context, accountID, status, chosen, onStateChanged);
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	/** Send a link directly from a {@link Card} (and optional owning {@link Status}). */
	public static void saveFromCard(
			Context context,
			@Nullable String accountID,
			@Nullable Card card,
			@Nullable Status status,
			@Nullable Runnable onStateChanged){
		if(context==null || card==null || TextUtils.isEmpty(card.url) || !ReadLaterClient.isConfigured())
			return;
		ReadLaterClient.ReadLaterItem item=ReadLaterClient.buildItemFromCard(
				card,
				status,
				GlobalUserPreferences.readLaterDefaultTags);
		executeSave(context, item, onStateChanged);
	}

	private static void dispatchStatusSave(
			Context context,
			@Nullable String accountID,
			Status status,
			@Nullable ReadLaterClient.LinkCandidate chosenLink,
			@Nullable Runnable onStateChanged){
		ReadLaterClient.ReadLaterItem item=ReadLaterClient.buildItemFromStatus(
				status,
				chosenLink,
				GlobalUserPreferences.readLaterDefaultTags);
		Runnable onSaved=()->{
			if(onStateChanged!=null)
				onStateChanged.run();
			if(GlobalUserPreferences.readLaterAlsoBookmark && accountID!=null && !status.bookmarked && !status.preview){
				alsoBookmarkStatus(context, accountID, status);
			}
		};
		executeSave(context, item, onStateChanged, onSaved);
	}

	private static void alsoBookmarkStatus(Context context, String accountID, Status status){
		AccountSession session=AccountSessionManager.getInstance().getAccount(accountID);
		if(session==null)
			return;
		if(!status.isRemote){
			session.getStatusInteractionController().setBookmarked(status, true);
			return;
		}
		UiUtils.lookupStatus(context, status, accountID, null, resolved->{
			if(resolved!=null && !resolved.bookmarked){
				session.getStatusInteractionController().setBookmarked(resolved, true);
			}
		});
	}

	/** Send an already-built {@link ReadLaterClient.ReadLaterItem}, handling in-flight/toast/retry UI. */
	public static void executeSave(
			Context context,
			@Nullable ReadLaterClient.ReadLaterItem item,
			@Nullable Runnable onStateChanged){
		executeSave(context, item, onStateChanged, null);
	}

	private static void executeSave(
			Context context,
			@Nullable ReadLaterClient.ReadLaterItem item,
			@Nullable Runnable onStateChanged,
			@Nullable Runnable onSuccessHook){
		if(context==null || item==null || item.url.isEmpty() || !ReadLaterClient.isConfigured())
			return;
		String key=item.canonicalKey.isEmpty() ? item.url : item.canonicalKey;
		if(ReadLaterClient.isInFlight(key))
			return;

		final ReadLaterClient.Config config=ReadLaterClient.Config.fromPreferences();
		final String serviceLabel=serviceDisplayName(context, config.service);

		ReadLaterClient.save(config, item, new Callback<>(){
			@Override
			public void onSuccess(Void result){
				if(onSuccessHook!=null)
					onSuccessHook.run();
				else if(onStateChanged!=null)
					onStateChanged.run();
				Snackbar.showMessage(context, context.getString(R.string.read_later_saved_to, serviceLabel), Snackbar.DURATION_SHORT);
			}

			@Override
			public void onError(ErrorResponse error){
				if(onStateChanged!=null)
					onStateChanged.run();
				String reason=extractErrorText(error);
				String msg=context.getString(R.string.read_later_save_failed, serviceLabel, reason);
				Activity activity=findAttachedActivity(context);
				if(activity!=null){
					final Snackbar[] holder=new Snackbar[1];
					Snackbar sb=new Snackbar.Builder(activity)
							.setText(msg)
							.setDuration(Snackbar.DURATION_LONG)
							.setAction(R.string.try_again, ()->{
								if(holder[0]!=null)
									holder[0].dismiss();
								executeSave(activity, item, onStateChanged, onSuccessHook);
							})
							.create();
					holder[0]=sb;
					sb.show();
				}else{
					Snackbar.showMessage(context, msg, Snackbar.DURATION_LONG);
				}
			}
		});

		if(onStateChanged!=null)
			onStateChanged.run();
	}

	private static CharSequence formatTwoLineChoice(String primary, String secondary, int secondaryColor){
		if(TextUtils.isEmpty(secondary) || secondary.equals(primary))
			return primary;
		SpannableStringBuilder ssb=new SpannableStringBuilder(primary).append('\n');
		int start=ssb.length();
		ssb.append(secondary);
		ssb.setSpan(new RelativeSizeSpan(0.84f), start, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		ssb.setSpan(new ForegroundColorSpan(secondaryColor), start, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return ssb;
	}

	private static String extractErrorText(@Nullable ErrorResponse error){
		if(error instanceof MastodonErrorResponse mer && !TextUtils.isEmpty(mer.error))
			return mer.error;
		return "Unknown error";
	}

	@Nullable
	private static Activity findAttachedActivity(@Nullable Context context){
		Context cur=context;
		while(cur instanceof ContextWrapper cw){
			if(cur instanceof Activity a){
				if(!a.isFinishing() && !a.isDestroyed() && a.getWindow()!=null && a.getWindow().getDecorView().getWindowToken()!=null)
					return a;
				return null;
			}
			cur=cw.getBaseContext();
		}
		return null;
	}
}
