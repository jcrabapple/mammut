package org.joinmastodon.android.ui.displayitems;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.ReadLaterClient;
import org.joinmastodon.android.api.requests.statuses.GetStatusSourceText;
import org.joinmastodon.android.api.requests.statuses.RevokeStatusQuote;
import org.joinmastodon.android.api.requests.statuses.SetStatusConversationMuted;
import org.joinmastodon.android.api.requests.statuses.SetStatusInteractionPolicies;
import org.joinmastodon.android.api.requests.statuses.SetStatusPinned;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.StatusUpdatedEvent;
import org.joinmastodon.android.fragments.AddAccountToListsFragment;
import org.joinmastodon.android.fragments.ComposeFragment;
import org.joinmastodon.android.fragments.ConversationsListFragment;
import org.joinmastodon.android.fragments.NotificationsListFragment;
import org.joinmastodon.android.fragments.ProfileFragment;
import org.joinmastodon.android.fragments.ThreadFragment;
import org.joinmastodon.android.fragments.report.ReportReasonChoiceFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Attachment;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.ReadLaterActions;
import org.joinmastodon.android.ui.Snackbar;
import org.joinmastodon.android.ui.sheets.ComposerVisibilitySheet;
import org.joinmastodon.android.ui.text.HtmlParser;
import org.joinmastodon.android.ui.utils.CustomEmojiHelper;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.utils.Tracking;
import org.parceler.Parcels;

import java.time.Instant;
import java.util.Locale;

import androidx.annotation.LayoutRes;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.imageloader.ImageLoaderViewHolder;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

public class HeaderStatusDisplayItem extends StatusDisplayItem{
	/** MAMMUT: suppresses the relative timestamp in the header subtitle. */
	public boolean hideTimestamp;

	private Account user;
	private Instant createdAt;
	private ImageLoaderRequest avaRequest;
	private String accountID;
	private CustomEmojiHelper emojiHelper=new CustomEmojiHelper();
	private SpannableStringBuilder parsedName;
	public final Status status;
	private boolean hasVisibilityToggle;
	boolean needBottomPadding;
	private String extraText;

	public HeaderStatusDisplayItem(String parentID, Account user, Instant createdAt, Callbacks callbacks, Context context, String accountID, Status status, String extraText){
		super(parentID, callbacks, context);
		this.user=user;
		this.createdAt=createdAt;
		avaRequest=new UrlImageLoaderRequest(GlobalUserPreferences.playGifs ? user.avatar : user.avatarStatic, V.dp(50), V.dp(50));
		this.accountID=accountID;
		parsedName=new SpannableStringBuilder(user.displayName);
		this.status=status;
		if(GlobalUserPreferences.customEmojiInNames)
			HtmlParser.parseCustomEmoji(parsedName, user.emojis);
		emojiHelper.setText(parsedName);
		if(status!=null){
			hasVisibilityToggle=status.sensitive || !TextUtils.isEmpty(status.spoilerText);
			if(!hasVisibilityToggle && !status.mediaAttachments.isEmpty()){
				for(Attachment att:status.mediaAttachments){
					if(att.type!=Attachment.Type.AUDIO){
						hasVisibilityToggle=true;
						break;
					}
				}
			}
		}
		this.extraText=extraText;
	}

	@Override
	public Type getType(){
		return Type.HEADER;
	}

	@Override
	public int getImageCount(){
		return 1+emojiHelper.getImageCount();
	}

	@Override
	public ImageLoaderRequest getImageRequest(int index){
		if(index>0){
			return emojiHelper.getImageRequest(index-1);
		}
		return avaRequest;
	}

	public static class Holder extends StatusDisplayItem.Holder<HeaderStatusDisplayItem> implements ImageLoaderViewHolder{
		private final TextView name, timeAndUsername, extraText;
		private final ImageView avatar, more;
		private final PopupMenu optionsMenu;
		private final View clickableThing;

		public Holder(Activity activity, ViewGroup parent){
			this(activity, R.layout.display_item_header, parent);
		}

		protected Holder(Activity activity, @LayoutRes int layout, ViewGroup parent){
			super(activity, layout, parent);
			name=findViewById(R.id.name);
			timeAndUsername=findViewById(R.id.time_and_username);
			avatar=findViewById(R.id.avatar);
			more=findViewById(R.id.more);
			extraText=findViewById(R.id.extra_text);
			clickableThing=findViewById(R.id.clickable_thing);
			if(clickableThing!=null)
				clickableThing.setOnClickListener(this::onAvaClick);
			avatar.setOutlineProvider(OutlineProviders.roundedRect(10));
			avatar.setClipToOutline(true);
			more.setOnClickListener(this::onMoreClick);

			optionsMenu=new PopupMenu(activity, more);
			optionsMenu.inflate(R.menu.post);
			if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.P && !UiUtils.isEMUI() && !UiUtils.isMagic())
				optionsMenu.getMenu().setGroupDividerEnabled(true);
			optionsMenu.setOnMenuItemClickListener(menuItem->{
				Account account=item.user;
				Relationship relationship=item.callbacks.getRelationship(account.id);
				int id=menuItem.getItemId();
				if(id==R.id.edit){
					final Bundle args=new Bundle();
					args.putString("account", item.accountID);
					args.putParcelable("editStatus", Parcels.wrap(item.status));
					if(TextUtils.isEmpty(item.status.content) && TextUtils.isEmpty(item.status.spoilerText)){
						Nav.go((Activity) item.context, ComposeFragment.class, args);
					}else{
						new GetStatusSourceText(item.status.id)
								.setCallback(new Callback<>(){
									@Override
									public void onSuccess(GetStatusSourceText.Response result){
										args.putString("sourceText", result.text);
										args.putString("sourceSpoiler", result.spoilerText);
										Nav.go((Activity) item.context, ComposeFragment.class, args);
									}

									@Override
									public void onError(ErrorResponse error){
										error.showToast(item.context);
									}
								})
								.wrapProgress((Activity) item.context, R.string.loading, true)
								.exec(item.accountID);
					}
				}else if(id==R.id.delete){
					UiUtils.confirmDeletePost((Activity) item.context, item.accountID, item.status, s->{});
				}else if(id==R.id.mute){
					UiUtils.confirmToggleMuteUser((Activity) item.context, item.accountID, account, relationship!=null && relationship.muting, r->{});
				}else if(id==R.id.block){
					UiUtils.confirmToggleBlockUser((Activity) item.context, item.accountID, account, relationship!=null && relationship.blocking, r->{});
				}else if(id==R.id.report){
					Bundle args=new Bundle();
					args.putString("account", item.accountID);
					args.putParcelable("status", Parcels.wrap(item.status));
					args.putParcelable("reportAccount", Parcels.wrap(item.status.account));
					args.putParcelable("relationship", Parcels.wrap(relationship));
					Nav.go((Activity) item.context, ReportReasonChoiceFragment.class, args);
				}else if(id==R.id.open_in_browser){
					UiUtils.launchWebBrowser(activity, item.status.url);
				}else if(id==R.id.follow){
					if(relationship==null)
						return true;
					ProgressDialog progress=new ProgressDialog(activity);
					progress.setCancelable(false);
					progress.setMessage(activity.getString(R.string.loading));
					UiUtils.performAccountAction(activity, account, item.accountID, relationship, null, visible->{
						if(visible)
							progress.show();
						else
							progress.dismiss();
					}, rel->{
						item.callbacks.putRelationship(account.id, rel);
						Snackbar.showMessage(activity, activity.getString(rel.following ? R.string.followed_user : rel.requested ? R.string.following_user_requested : R.string.unfollowed_user, account.getDisplayUsername()), Snackbar.DURATION_SHORT);
					});
				}else if(id==R.id.bookmark){
					AccountSessionManager.getInstance().getAccount(item.accountID).getStatusInteractionController().setBookmarked(item.status, !item.status.bookmarked);
				}else if(id==R.id.send_to_read_later){
					ReadLaterActions.saveFromStatus(activity, item.accountID, item.status, null);
				}else if(id==R.id.share){
					UiUtils.openSystemShareSheet(activity, item.status);
				}else if(id==R.id.share_as_image){
					UiUtils.shareImage(activity, item.accountID, item.status);
				}else if(id==R.id.save_image){
					UiUtils.saveImage(activity, item.accountID, item.status);
				}else if(id==R.id.translate){
					item.callbacks.togglePostTranslation(item.status, item.parentID);
				}else if(id==R.id.add_to_list){
					Bundle args=new Bundle();
					args.putString("account", item.accountID);
					args.putParcelable("targetAccount", Parcels.wrap(account));
					Nav.go(activity, AddAccountToListsFragment.class, args);
				}else if(id==R.id.copy_link){
					// MAMMUT: port from upstream master
					String copyUrl=GlobalUserPreferences.removeTrackingParams ? Tracking.removeTrackingParameters(item.status.url) : item.status.url;
					activity.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(null, copyUrl));
					UiUtils.maybeShowTextCopiedToast(activity);
				}else if(id==R.id.pin){
					new SetStatusPinned(item.status.id, !item.status.pinned)
							.setCallback(new Callback<>(){
								@Override
								public void onSuccess(Status result){
									item.status.pinned=!item.status.pinned;
									new Snackbar.Builder(activity)
											.setText(item.status.pinned ? R.string.post_pinned : R.string.post_unpinned)
											.show();
								}

								@Override
								public void onError(ErrorResponse error){
									error.showToast(activity);
								}
							})
							.wrapProgress(activity, R.string.loading, true)
							.exec(item.accountID);
				}else if(id==R.id.mute_conversation){
					// MAMMUT: port from upstream master — confirm, toast and broadcast the change
					UiUtils.confirmToggleMuteConversation(activity, item.accountID, item.status, ()->{});
				}else if(id==R.id.delete_conversation){
					if(item.callbacks instanceof ConversationsListFragment clf)
						clf.confirmDeleteConversation(item.parentID);
				}else if(id==R.id.change_quote_policy){
					ComposerVisibilitySheet sheet=new ComposerVisibilitySheet(activity, item.status.visibility, item.status.quoteApproval.toQuotePolicy(),
							false, false, StatusPrivacy.PUBLIC, item.accountID, (s, visibility, policy)->{
						new SetStatusInteractionPolicies(item.status.id, policy)
								.setCallback(new Callback<>(){
									@Override
									public void onSuccess(Status result){
										item.status.quoteApproval=result.quoteApproval;
										s.dismiss();
									}

									@Override
									public void onError(ErrorResponse error){
										error.showToast(activity);
									}
								})
								.wrapProgress(activity, R.string.loading, true)
								.exec(item.accountID);
						return false;
					});
					sheet.show();
				}else if(id==R.id.remove_quote){
					new M3AlertDialogBuilder(activity)
							.setTitle(R.string.remove_quote_confirm_title)
							.setMessage(R.string.remove_quote_confirm)
							.setPositiveButton(R.string.remove_quote_button, (dlg, which)->{
								new RevokeStatusQuote(item.status.quote.quotedStatus.id, item.status.id)
										.setCallback(new Callback<>(){
											@Override
											public void onSuccess(Status result){
												item.status.quote=result.quote;
												E.post(new StatusUpdatedEvent(item.status));
											}

											@Override
											public void onError(ErrorResponse error){
												error.showToast(activity);
											}
										})
										.wrapProgress(activity, R.string.loading, true)
										.exec(item.accountID);
							})
							.setNegativeButton(R.string.cancel, null)
							.show();
				}
				return true;
			});
		}

		@SuppressLint("SetTextI18n")
		@Override
		public void onBind(HeaderStatusDisplayItem item){
			name.setText(item.parsedName);
			String time;
			if(item.status==null || item.status.editedAt==null)
				time=UiUtils.formatRelativeTimestamp(itemView.getContext(), item.createdAt);
			else
				time=item.context.getString(R.string.edited_timestamp, UiUtils.formatRelativeTimestamp(itemView.getContext(), item.status.editedAt));

			// MAMMUT: port from upstream master — pronouns in timelines and threads
			// MAMMUT: hosts that show the absolute time per post (Catch up) drop the
			// relative one rather than printing the same moment twice.
			String subtitle=item.hideTimestamp ? "@"+item.user.acct : time+" · @"+item.user.acct;
			boolean showPronouns=item.callbacks instanceof ThreadFragment
					? GlobalUserPreferences.displayPronounsInThreads
					: GlobalUserPreferences.displayPronounsInTimelines;
			if(showPronouns){
				java.util.Optional<String> pronouns=UiUtils.extractPronouns(item.context, item.user);
				if(pronouns.isPresent())
					subtitle+=" · "+pronouns.get();
			}
			timeAndUsername.setText(subtitle);
			itemView.setPadding(itemView.getPaddingLeft(), itemView.getPaddingTop(), itemView.getPaddingRight(), item.needBottomPadding ? V.dp(6) : V.dp(4));
			if(TextUtils.isEmpty(item.extraText)){
				extraText.setVisibility(View.GONE);
			}else{
				extraText.setVisibility(View.VISIBLE);
				extraText.setText(item.extraText);
			}
			if(clickableThing!=null){
				clickableThing.setContentDescription(item.context.getString(R.string.avatar_description, item.user.acct));
			}
		}

		@Override
		public void setImage(int index, Drawable drawable){
			if(index>0){
				item.emojiHelper.setImageDrawable(index-1, drawable);
				name.invalidate();
			}else{
				avatar.setImageDrawable(drawable);
			}
			if(drawable instanceof Animatable)
				((Animatable) drawable).start();
		}

		@Override
		public void clearImage(int index){
			if(index==0){
				avatar.setImageResource(R.drawable.image_placeholder);
				return;
			}
			setImage(index, null);
		}

		private void onAvaClick(View v){
			Bundle args=new Bundle();
			args.putString("account", item.accountID);
			args.putParcelable("profileAccount", Parcels.wrap(item.user));
			Nav.go((Activity) item.context, ProfileFragment.class, args);
		}

		private void onMoreClick(View v){
			updateOptionsMenu();
			optionsMenu.show();
		}

		private void updateOptionsMenu(){
			if(item.context==null)
				return;
			Account account=item.user;
			Relationship relationship=item.callbacks.getRelationship(account.id);
			Menu menu=optionsMenu.getMenu();
			boolean isOwnPost=AccountSessionManager.getInstance().isSelf(item.accountID, account);
			// MAMMUT: port from upstream master — optionally only offer translation on opened posts
			Status contentStatusForTranslate=item.status!=null ? item.status.getContentStatus() : null;
			boolean canTranslate=contentStatusForTranslate!=null && contentStatusForTranslate.isEligibleForTranslation()
					&& (!GlobalUserPreferences.translateButtonOpenedOnly || item.callbacks instanceof ThreadFragment);
			MenuItem translate=menu.findItem(R.id.translate);
			translate.setVisible(canTranslate);
			if(canTranslate){
				if(item.status.translationState==Status.TranslationState.SHOWN){
					translate.setTitle(R.string.translation_show_original);
				}else if(org.joinmastodon.android.api.LibreTranslateClient.isDifferentLanguage(contentStatusForTranslate.language, Locale.getDefault().getLanguage())){
					String displayLang=Locale.forLanguageTag(contentStatusForTranslate.language).getDisplayLanguage();
					if(!TextUtils.isEmpty(displayLang))
						translate.setTitle(item.context.getString(R.string.translate_post, displayLang));
					else
						translate.setTitle(R.string.sk_translate_post);
				}else{
					translate.setTitle(R.string.sk_translate_post);
				}
			}
			menu.findItem(R.id.edit).setVisible(item.status!=null && isOwnPost);
			menu.findItem(R.id.delete).setVisible(item.status!=null && isOwnPost);
			menu.findItem(R.id.change_quote_policy).setVisible(item.status!=null && isOwnPost && item.status.quoteApproval!=null && (item.status.visibility==StatusPrivacy.PUBLIC || item.status.visibility==StatusPrivacy.UNLISTED));
			menu.findItem(R.id.open_in_browser).setVisible(item.status!=null);
			MenuItem mute=menu.findItem(R.id.mute);
			MenuItem block=menu.findItem(R.id.block);
			MenuItem report=menu.findItem(R.id.report);
			MenuItem follow=menu.findItem(R.id.follow);
			MenuItem bookmark=menu.findItem(R.id.bookmark);
			MenuItem sendToReadLater=menu.findItem(R.id.send_to_read_later);
			MenuItem pin=menu.findItem(R.id.pin);
			MenuItem muteConversation=menu.findItem(R.id.mute_conversation);
			MenuItem deleteConversation=menu.findItem(R.id.delete_conversation);
			MenuItem removeQuote=menu.findItem(R.id.remove_quote);
			MenuItem shareAsImage=menu.findItem(R.id.share_as_image);
			MenuItem saveImage=menu.findItem(R.id.save_image);
			boolean canSendToReadLater=item.status!=null && !item.status.preview && ReadLaterClient.isConfigured();
			sendToReadLater.setVisible(canSendToReadLater);
			if(canSendToReadLater){
				sendToReadLater.setTitle(item.context.getString(
						R.string.read_later_send_to,
						ReadLaterActions.serviceDisplayName(item.context, GlobalUserPreferences.readLaterService)));
			}
			if(item.status!=null){
				Status contentStatus=item.status.getContentStatus();
				boolean canShareAsImage=!TextUtils.isEmpty(contentStatus.content) || !contentStatus.mediaAttachments.isEmpty();
				shareAsImage.setVisible(canShareAsImage);
				saveImage.setVisible(canShareAsImage);

				// MOSHIDON
				bookmark.setVisible(/* true */ false);

				bookmark.setTitle(item.status.bookmarked ? R.string.remove_bookmark : R.string.add_bookmark);
				pin.setVisible(item.status.pinned!=null);
				if(item.status.pinned!=null){
					pin.setTitle(item.status.pinned ? R.string.unpin_post : R.string.pin_post);
				}
			}else{
				bookmark.setVisible(false);
				pin.setVisible(false);
				removeQuote.setVisible(false);
				shareAsImage.setVisible(false);
				saveImage.setVisible(false);
			}
			if(isOwnPost){
				mute.setVisible(false);
				block.setVisible(false);
				report.setVisible(false);
				follow.setVisible(false);
				removeQuote.setVisible(false);
			}else{
				mute.setVisible(true);
				block.setVisible(true);
				report.setVisible(true);

				String truncatedName=account.displayName.length()>20 ? (account.displayName.substring(0, 15)+"…") : account.displayName;

				follow.setVisible(relationship==null || relationship.following || (!relationship.blocking && !relationship.blockedBy && !relationship.domainBlocking && !relationship.muting));
				mute.setTitle(item.context.getString(relationship!=null && relationship.muting ? R.string.unmute_user : R.string.mute_user, truncatedName));
				block.setTitle(item.context.getString(relationship!=null && relationship.blocking ? R.string.unblock_user : R.string.block_user, truncatedName));
				report.setTitle(item.context.getString(R.string.report_user, truncatedName));
				follow.setTitle(item.context.getString(relationship!=null && relationship.following ? R.string.unfollow_user : R.string.follow_user, truncatedName));

				if(item.status.quote!=null && item.status.quote.quotedStatus!=null && AccountSessionManager.getInstance().isSelf(item.accountID, item.status.quote.quotedStatus.account)){
					removeQuote.setVisible(true);
					removeQuote.setTitle(item.context.getString(R.string.remove_quote, truncatedName));
				}else{
					removeQuote.setVisible(false);
				}
			}
			boolean isConversations=item.callbacks instanceof ConversationsListFragment;
			if(item.status!=null && (item.status.muted!=null || isConversations)){
				muteConversation.setVisible(isOwnPost || item.callbacks instanceof NotificationsListFragment || isConversations);
				muteConversation.setTitle(Boolean.TRUE.equals(item.status.muted) ? R.string.unmute_conversation : R.string.mute_conversation);
			}else{
				muteConversation.setVisible(false);
			}
			if(deleteConversation!=null)
				deleteConversation.setVisible(isConversations);
			menu.findItem(R.id.add_to_list).setVisible(relationship!=null && relationship.following);
		}
	}
}
