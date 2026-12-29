package org.joinmastodon.android.ui.utils;

import android.app.Activity;
import android.app.Fragment;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toolbar;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.fragments.HomeFragment;
import org.joinmastodon.android.fragments.ProfileFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.ui.NavDestination;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.sheets.AccountSwitcherSheet;

import me.grishka.appkit.Nav;
import me.grishka.appkit.imageloader.ViewImageLoader;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

/**
 * MAMMUT: helpers for the destination toolbars of the FAB navigation. The avatar
 * sits at the start of the top app bar (tap: own profile; long-press: account
 * switcher) and the search entry point lives at its end, per the approved design.
 */
public class NavToolbarUtils{
	private NavToolbarUtils(){}

	public static final int AVATAR_TITLE_GAP_DP=16;

	/**
	 * Adds the self-profile avatar as a leading control of the given toolbar.
	 * Call only for fragments hosted as root destinations (i.e. children of
	 * HomeFragment), never for pushed fragments that need the back arrow.
	 *
	 * Because android.widget.Toolbar always lays out its built-in title/subtitle
	 * views independently of custom START views (leaving almost no breathing room
	 * between them), we group the avatar and title/subtitle inside a single leading
	 * header row with a consistent 16dp gap.
	 */
	public static void addAvatarButton(Activity activity, Toolbar toolbar, Fragment hostFragment, String accountID){
		if(toolbar.findViewById(R.id.nav_toolbar_avatar)!=null)
			return;
		CharSequence title=toolbar.getTitle();
		CharSequence subtitle=toolbar.getSubtitle();
		boolean hasTitle=!TextUtils.isEmpty(title) || !TextUtils.isEmpty(subtitle);

		// MAMMUT: no M3 Icon style here — it paints a persistent tonal tile behind the avatar,
		// which reads as a stuck ripple and does not match the borderless controls beside it
		ImageButton avatar=new ImageButton(activity);
		avatar.setBackground(activity.getDrawable(R.drawable.bg_round_ripple));
		avatar.setId(R.id.nav_toolbar_avatar);
		avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
		int size=V.dp(40);
		avatar.setContentDescription(activity.getString(R.string.my_profile));
		avatar.setOutlineProvider(OutlineProviders.OVAL);
		avatar.setClipToOutline(true);
		Account self=AccountSessionManager.getInstance().getAccount(accountID).self;
		ViewImageLoader.loadWithoutAnimation(avatar, null, new UrlImageLoaderRequest(self.avatar, V.dp(40), V.dp(40)));
		avatar.setOnClickListener(v->openSelfProfile(activity, accountID));
		avatar.setOnLongClickListener(v->{
			if(hostFragment instanceof HomeFragment hf){
				new AccountSwitcherSheet(activity, hf).show();
				return true;
			}
			return false;
		});

		if(hasTitle){
			toolbar.setTitle(null);
			toolbar.setSubtitle(null);
			toolbar.setContentInsetsRelative(V.dp(16), toolbar.getContentInsetEnd());

			LinearLayout header=new LinearLayout(activity);
			header.setOrientation(LinearLayout.HORIZONTAL);
			header.setGravity(Gravity.CENTER_VERTICAL);

			LinearLayout.LayoutParams avatarLp=new LinearLayout.LayoutParams(size, size);
			header.addView(avatar, avatarLp);

			LinearLayout titleBlock=new LinearLayout(activity);
			titleBlock.setOrientation(LinearLayout.VERTICAL);
			titleBlock.setGravity(Gravity.CENTER_VERTICAL);
			LinearLayout.LayoutParams blockLp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			blockLp.setMarginStart(V.dp(AVATAR_TITLE_GAP_DP));
			blockLp.setMarginEnd(V.dp(8));

			if(!TextUtils.isEmpty(title)){
				TextView titleView=new TextView(activity);
				titleView.setTextAppearance(R.style.action_bar_title);
				titleView.setTextColor(UiUtils.getThemeColor(activity, R.attr.colorM3OnSurface));
				titleView.setSingleLine(true);
				titleView.setEllipsize(TextUtils.TruncateAt.END);
				titleView.setText(title);
				titleBlock.addView(titleView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			}
			if(!TextUtils.isEmpty(subtitle)){
				TextView subtitleView=new TextView(activity);
				subtitleView.setTextAppearance(R.style.action_bar_subtitle);
				subtitleView.setTextColor(UiUtils.getThemeColor(activity, R.attr.colorM3OnSurfaceVariant));
				subtitleView.setSingleLine(true);
				subtitleView.setEllipsize(TextUtils.TruncateAt.END);
				subtitleView.setText(subtitle);
				titleBlock.addView(subtitleView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			}

			header.addView(titleBlock, blockLp);
			Toolbar.LayoutParams headerLp=new Toolbar.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START|Gravity.CENTER_VERTICAL);
			toolbar.addView(header, 0, headerLp);
		}else{
			Toolbar.LayoutParams lp=new Toolbar.LayoutParams(size, size, Gravity.START|Gravity.CENTER_VERTICAL);
			lp.setMarginStart(V.dp(4));
			lp.setMarginEnd(V.dp(AVATAR_TITLE_GAP_DP));
			avatar.setLayoutParams(lp);
			toolbar.addView(avatar, 0);
		}
	}

	/**
	 * Adds the persistent unread-notification chip to the end of a root destination's toolbar.
	 * It exists because the bottom tab bar used to carry that count: with the bar gone, the FAB
	 * badge is the only place it survives, and the FAB hides on scroll.
	 */
	public static void addUnreadChip(Activity activity, Toolbar toolbar, Fragment host, String accountID){
		if(toolbar.findViewById(R.id.nav_unread_chip)!=null)
			return;
		View chip=LayoutInflater.from(activity).inflate(R.layout.nav_unread_chip, toolbar, false);
		Toolbar.LayoutParams lp=new Toolbar.LayoutParams(V.dp(48), V.dp(48), Gravity.END|Gravity.CENTER_VERTICAL);
		chip.setLayoutParams(lp);
		toolbar.addView(chip);
		bindUnreadChip(chip, host, accountID);
	}

	/**
	 * Wires an already-inflated chip (the home toolbar carries one in its own layout) to the
	 * shared unread store and to the Notifications destination.
	 */
	public static void bindUnreadChip(View chip, Fragment host, String accountID){
		TextView badge=chip.findViewById(R.id.nav_unread_badge);
		ImageButton button=chip.findViewById(R.id.nav_unread_button);
		if(badge==null || button==null)
			return;

		Activity activity=(Activity) chip.getContext();
		UnreadNotificationStore.Listener listener=(count, more)->{
			if(count<=0){
				badge.setVisibility(View.GONE);
				button.setContentDescription(activity.getString(R.string.nav_destination_notifications));
			}else{
				boolean capped=more || count>99;
				badge.setText(capped ? (Math.min(count, 99)+"+") : String.valueOf(count));
				badge.setVisibility(View.VISIBLE);
				button.setContentDescription(activity.getResources().getQuantityString(R.plurals.nav_cd_notifications_unread, count, count));
			}
		};

		final boolean[] registered={false};
		Runnable register=()->{
			if(!registered[0]){
				registered[0]=true;
				// MAMMUT: audit R3 F3 — the chip only ever sees its own account's counts
				UnreadNotificationStore.addListener(listener, accountID);
			}
		};
		Runnable unregister=()->{
			if(registered[0]){
				registered[0]=false;
				UnreadNotificationStore.removeListener(listener);
			}
		};
		chip.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
			@Override public void onViewAttachedToWindow(View v){ register.run(); }
			@Override public void onViewDetachedFromWindow(View v){ unregister.run(); }
		});
		if(chip.isAttachedToWindow())
			register.run();

		button.setOnClickListener(v->{
			HomeFragment home=host instanceof HomeFragment hf ? hf
					: host.getParentFragment() instanceof HomeFragment hf2 ? hf2 : null;
			if(home!=null)
				home.setDestination(NavDestination.NOTIFICATIONS);
		});
		button.setOnLongClickListener(v->{
			markAllNotificationsRead(activity, accountID);
			return true;
		});
	}

	/**
	 * Long-press on the bell: write the notifications marker at the newest
	 * notification, then update the shared unread store. The store is touched only
	 * after the server accepted the marker — and then by recomputing, not by forcing
	 * zero, so a push that arrived while the save was in flight is not erased
	 * (MAMMUT: audit R3 F9).
	 */
	private static void markAllNotificationsRead(Activity activity, String accountID){
		new org.joinmastodon.android.api.requests.notifications.GetNotificationsV1(null, 1, java.util.EnumSet.allOf(org.joinmastodon.android.model.NotificationType.class))
				.setCallback(new me.grishka.appkit.api.Callback<java.util.List<org.joinmastodon.android.model.Notification>>(){
					@Override
					public void onSuccess(java.util.List<org.joinmastodon.android.model.Notification> result){
						if(storeUpdateAfterSave(result.isEmpty())==StoreUpdateAfterSave.CLEAR){
							UnreadNotificationStore.markRead(accountID);
							org.joinmastodon.android.ui.Snackbar.showMessage(activity, R.string.nav_notifications_marked_read, org.joinmastodon.android.ui.Snackbar.DURATION_SHORT);
							return;
						}
						markAllNotificationsReadServerOnly(activity, accountID, result.get(0).id, ()->{
							// Recompute instead of forcing zero: the save covered everything
							// up to the fetched id, but a push may have landed after the fetch.
							UnreadNotificationStore.refresh(accountID, true);
							org.joinmastodon.android.ui.Snackbar.showMessage(activity, R.string.nav_notifications_marked_read, org.joinmastodon.android.ui.Snackbar.DURATION_SHORT);
						});
					}

					@Override
					public void onError(me.grishka.appkit.api.ErrorResponse error){
						org.joinmastodon.android.ui.Snackbar.showMessage(activity, R.string.nav_notifications_mark_read_failed, org.joinmastodon.android.ui.Snackbar.DURATION_SHORT);
					}
				})
				.exec(accountID);
	}

	/**
	 * MAMMUT: audit R3 F11 — one shared, account-scoped mark-all-read path for the bell
	 * long-press and the notifications menu. Local state (local marker, unread store)
	 * commits only after the server accepted the marker; a failed write leaves both
	 * untouched and reports the failure.
	 */
	public static void markAllNotificationsReadServerOnly(Activity activity, String accountID, String newestId, Runnable onSuccess){
		commitMarkerAfterServerSuccess(accountID, newestId, (id, onServerSuccess, onServerError)->
				new org.joinmastodon.android.api.requests.markers.SaveMarkers(null, id)
						.setCallback(new me.grishka.appkit.api.Callback<org.joinmastodon.android.model.TimelineMarkers>(){
							@Override
							public void onSuccess(org.joinmastodon.android.model.TimelineMarkers r){
								onServerSuccess.run();
							}

							@Override
							public void onError(me.grishka.appkit.api.ErrorResponse error){
								onServerError.run();
							}
						})
						.exec(accountID),
				()->{
					AccountSessionManager.get(accountID).setNotificationsMarker(newestId, false);
					if(onSuccess!=null)
						onSuccess.run();
				},
				()->org.joinmastodon.android.ui.Snackbar.showMessage(activity, R.string.nav_notifications_mark_read_failed, org.joinmastodon.android.ui.Snackbar.DURATION_SHORT));
	}

	/**
	 * Pure transport-splitting core of the server-success-only marker commit: the
	 * transport performs the SaveMarkers request and calls back; local state only
	 * advances through {@code onCommitted}. Testable with a fake transport.
	 */
	public static void commitMarkerAfterServerSuccess(String accountID, String newestId, MarkerSaveTransport transport, Runnable onCommitted, Runnable onFailed){
		transport.save(newestId, onCommitted, onFailed);
	}

	public interface MarkerSaveTransport{
		void save(String newestId, Runnable onServerSuccess, Runnable onServerError);
	}

	/**
	 * MAMMUT: audit R3 F9 — after a successful marker save the store recomputes
	 * ({@link StoreUpdateAfterSave#REFRESH}) instead of being forced to zero, so a
	 * push that arrived between the newest-id fetch and the save keeps the badge at 1.
	 * Only a genuinely empty notification list clears outright.
	 */
	enum StoreUpdateAfterSave{
		CLEAR,
		REFRESH
	}

	static StoreUpdateAfterSave storeUpdateAfterSave(boolean fetchReturnedEmpty){
		return fetchReturnedEmpty ? StoreUpdateAfterSave.CLEAR : StoreUpdateAfterSave.REFRESH;
	}

	public static void openSelfProfile(Activity activity, String accountID){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("profileAccount", org.parceler.Parcels.wrap(AccountSessionManager.getInstance().getAccount(accountID).self));
		Nav.go(activity, ProfileFragment.class, args);
	}

	/**
	 * The search entry point: opens Discover the same way the old search tab did.
	 */
	public static void openDiscover(Activity activity, String accountID){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		Nav.go(activity, org.joinmastodon.android.fragments.discover.DiscoverFragment.class, args);
	}
}
