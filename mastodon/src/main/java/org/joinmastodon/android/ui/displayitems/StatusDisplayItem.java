package org.joinmastodon.android.ui.displayitems;

import android.app.Activity;
import android.app.Fragment;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.FediScrobbleClient;
import org.joinmastodon.android.fragments.BaseStatusListFragment;
import org.joinmastodon.android.fragments.ProfileFragment;
import org.joinmastodon.android.fragments.ThreadFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Attachment;
import org.joinmastodon.android.model.DisplayItemsParent;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.FilterAction;
import org.joinmastodon.android.model.FilterResult;
import org.joinmastodon.android.model.Poll;
import org.joinmastodon.android.model.Quote;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.PhotoLayoutHelper;
import org.joinmastodon.android.ui.photoviewer.PhotoViewerHost;
import org.joinmastodon.android.ui.text.HtmlParser;
import org.joinmastodon.android.ui.utils.MediaAttachmentViewController;
import org.joinmastodon.android.ui.viewholders.AccountViewHolder;
import org.joinmastodon.android.utils.TypedObjectPool;
import org.parceler.Parcels;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import me.grishka.appkit.Nav;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.utils.BindableViewHolder;
import me.grishka.appkit.utils.V;
import me.grishka.appkit.views.UsableRecyclerView;

public abstract class StatusDisplayItem{
	public final String parentID;
	public final Callbacks callbacks;
	public Context context;
	public boolean fullWidth; // aka "highlighted"
	public boolean isQuote;
	public int index;

	public static final int FLAG_FULL_WIDTH=1;
	public static final int FLAG_NO_FOOTER=1 << 1;
	public static final int FLAG_CHECKABLE=1 << 2;
	public static final int FLAG_MEDIA_FORCE_HIDDEN=1 << 3;
	public static final int FLAG_NO_HEADER=1 << 4;
	public static final int FLAG_NO_IN_REPLY_TO=1 << 5;
	public static final int FLAG_IS_QUOTE=1 << 6;

	// MOSHIDON:
	public static final int FLAG_NO_TRANSLATE=1 << 7;
	public static final int FLAG_NO_EMOJI_REACTIONS=1 << 8;
	public static final int FLAG_IS_FOR_QUOTE=1 << 9;
	public static final int FLAG_NO_MEDIA_PREVIEW=1 << 10;
	public static final int FLAG_NO_LINK_CARD=1 << 11;
	public static final int FLAG_INSET=11;

	// MOSHIDON: FIXME: this may not be needed anymore
	public boolean inset; // aka "a quote toot" or notifications
	public Status status; // for quote toots and other things. May this not break

	public StatusDisplayItem(String parentID, Callbacks callbacks, Context context){
		this.parentID=parentID;
		this.callbacks=callbacks;
		this.context=context;
	}

	public abstract Type getType();

	public int getImageCount(){
		return 0;
	}

	public ImageLoaderRequest getImageRequest(int index){
		return null;
	}

	public static BindableViewHolder<? extends StatusDisplayItem> createViewHolder(Type type, Activity activity, ViewGroup parent, Fragment parentFragment){
		return switch(type){
			case HEADER -> new HeaderStatusDisplayItem.Holder(activity, parent);
			case HEADER_CHECKABLE -> new CheckableHeaderStatusDisplayItem.Holder(activity, parent);
			case HEADER_COMPACT -> new CompactHeaderStatusDisplayItem.Holder(activity, parent);

			// MOSHIDON: we use the custom one
			case REBLOG_OR_REPLY_LINE -> new ReblogOrReplyLineCustomStatusDisplayItem.Holder(activity, parent);

			case TEXT -> new TextStatusDisplayItem.Holder(activity, parent);
			case AUDIO -> new AudioStatusDisplayItem.Holder(activity, parent);
			case POLL_OPTION -> new PollOptionStatusDisplayItem.Holder(activity, parent);
			case POLL_FOOTER -> new PollFooterStatusDisplayItem.Holder(activity, parent);
			case CARD_LARGE -> new LinkCardStatusDisplayItem.Holder(activity, parent, true, parentFragment.getArguments().getString("account"));
			case CARD_COMPACT -> new LinkCardStatusDisplayItem.Holder(activity, parent, false, parentFragment.getArguments().getString("account"));
			case FOOTER -> new FooterStatusDisplayItem.Holder(activity, parent);
			case ACCOUNT -> new AccountStatusDisplayItem.Holder(new AccountViewHolder(parentFragment, parent, null));
			case HASHTAG -> new HashtagStatusDisplayItem.Holder(activity, parent);
			case GAP -> new GapStatusDisplayItem.Holder(activity, parent);
			case EXTENDED_FOOTER -> new ExtendedFooterStatusDisplayItem.Holder(activity, parent);
			case MEDIA_GRID -> new MediaGridStatusDisplayItem.Holder(activity, parent);
			// MAMMUT: port from upstream master
			case PREVIEWLESS_MEDIA_GRID -> new PreviewlessMediaGridStatusDisplayItem.Holder(activity, parent);
			case FILE -> new FileStatusDisplayItem.Holder(activity, parent);
			case SPOILER, FILTER_SPOILER -> new SpoilerStatusDisplayItem.Holder(activity, parent, type);
			case SECTION_HEADER -> new SectionHeaderStatusDisplayItem.Holder(activity, parent);
			case NOTIFICATION_HEADER -> new NotificationHeaderStatusDisplayItem.Holder(activity, parent);
			case INLINE_STATUS -> new InlineStatusStatusDisplayItem.Holder(activity, parent);
			case NOTIFICATION_WITH_BUTTON -> new NotificationWithButtonStatusDisplayItem.Holder(activity, parent);
			case FOLLOW_REQUEST_ACTIONS -> new FollowRequestActionsDisplayItem.Holder(activity, parent);
			case QUOTE_ERROR -> new QuoteErrorStatusDisplayItem.Holder(activity, parent);
			case NESTED_QUOTE -> new NestedQuoteStatusDisplayItem.Holder(activity, parent);
			// MOSHIDON:
			case DUMMY -> new DummyStatusDisplayItem.Holder(activity);
			case EMOJI_REACTIONS -> new EmojiReactionsStatusDisplayItem.Holder(activity, parent);
			// MAMMUT: Catch up (docs/CATCH-UP-SPEC.md) — grouped reading view. These are
			// display-item compositions on the existing recycled-view machinery; no new
			// holder plumbing beyond this switch.
			case CATCH_UP_HEADER -> new CatchUpHeaderStatusDisplayItem.Holder(activity, parent);
			case CATCH_UP_FOOTER -> new CatchUpFooterStatusDisplayItem.Holder(activity, parent);
			case CATCH_UP_PROGRESS -> new CatchUpProgressStatusDisplayItem.Holder(activity, parent);
			case CATCH_UP_TIMESTAMP -> new CatchUpTimestampStatusDisplayItem.Holder(activity, parent);
			// MAMMUT: Reading Room unroll mode (docs/READING-ROOM-SPEC.md §5) — the
			// side-branch marker and the end-of-story footer.
			case UNROLL_MARKER -> new UnrollBranchMarkerStatusDisplayItem.Holder(activity, parent);
			case UNROLL_FOOTER -> new UnrollFooterStatusDisplayItem.Holder(activity, parent);
			case FEDISCROBBLE_PILL -> new FediScrobblePillStatusDisplayItem.Holder(activity, parent);
			case TOP_LINK_HEADER -> new TopLinkHeaderStatusDisplayItem.Holder(activity, parent);
			case TOP_LINK_EXPAND -> new TopLinkExpandStatusDisplayItem.Holder(activity, parent);
			case TOP_LINK_SECTION_HEADER -> new TopLinkSectionHeaderStatusDisplayItem.Holder(activity, parent);
			case TOP_LINK_DIVIDER -> new TopLinkDividerStatusDisplayItem.Holder(activity, parent);
			case DELETED_CONVERSATION -> new DeletedConversationStatusDisplayItem.Holder(activity, parent);
			case ANNOUNCEMENT_HEADER -> new AnnouncementHeaderStatusDisplayItem.Holder(activity, parent);
			};
	}

	public static ArrayList<StatusDisplayItem> buildItems(BaseStatusListFragment<?> fragment, Status status, String accountID, DisplayItemsParent parentObject, Map<String, Account> knownAccounts, boolean addFooter){
		int flags=0;
		if(!addFooter)
			flags|=FLAG_NO_FOOTER;
		return buildItems(fragment, fragment.getActivity(), status, accountID, parentObject, knownAccounts, flags);
	}

	// MOSHIDON: may the overload not make me sad later
	public static ArrayList<StatusDisplayItem> buildItems(Context context, Status status, String accountID, DisplayItemsParent parentObject, Map<String, Account> knownAccounts, int flags){
		return buildItems(null, context, status, accountID, parentObject, knownAccounts, flags);
	}

	public static ArrayList<StatusDisplayItem> buildItems(Callbacks callbacks, Context context, Status status, String accountID, DisplayItemsParent parentObject, Map<String, Account> knownAccounts, int flags){
		if(callbacks==null)
			callbacks=new NoOpCallbacks(context);
		String parentID=parentObject.getID();
		ArrayList<StatusDisplayItem> items=new ArrayList<>();
		Status statusForContent=status.getContentStatus();
		StatusDisplayItem header=null;
		boolean hideCounts=!GlobalUserPreferences.showInteractionCounts;
		if((flags & FLAG_NO_HEADER)==0){
			if(status.reblog!=null){
				View.OnClickListener boosterClick=buildAccountProfileClickListener(accountID, status.account, context);
				// MOSHIDON: this is for the avatar icons in the reblog line
				items.add(new ReblogOrReplyLineCustomStatusDisplayItem(parentID, callbacks, context, context.getString(R.string.user_boosted, status.account.getDisplayName()), status.account.emojis, R.drawable.ic_repeat_wght700_20px, null, boosterClick, context.getString(R.string.user_boosted, status.account.displayName), status.account));
			}else if(status.inReplyToAccountId!=null && knownAccounts.containsKey(status.inReplyToAccountId) && (flags & FLAG_NO_IN_REPLY_TO)==0){
				Account account=Objects.requireNonNull(knownAccounts.get(status.inReplyToAccountId));
				// MOSHIDON: this is for the avatar icons in the reply line
				items.add(new ReblogOrReplyLineCustomStatusDisplayItem(parentID, callbacks, context, context.getString(R.string.in_reply_to, account.getDisplayName()), account.emojis, R.drawable.ic_reply_wght700_20px, null, null, context.getString(R.string.in_reply_to, account.displayName), account));
			}
			if((flags & FLAG_CHECKABLE)!=0)
				items.add(header=new CheckableHeaderStatusDisplayItem(parentID, statusForContent.account, statusForContent.createdAt, callbacks, context, accountID, statusForContent, null));
			else if((flags &FLAG_IS_QUOTE)!=0)
				items.add(header=new CompactHeaderStatusDisplayItem(parentID, statusForContent.account, statusForContent.createdAt, callbacks, context, accountID, statusForContent));
			else
				items.add(header=new HeaderStatusDisplayItem(parentID, statusForContent.account, statusForContent.createdAt, callbacks, context, accountID, statusForContent, null));
		}

		boolean filtered=false; // whole-post spoiler: Warn, Hide, or an unknown action
		boolean blurFiltered=false; // Blur: media covered, text stays readable
		String filterTitle=null;
		FilterResult effectiveResult=FilterResult.getEffectiveResult(status.filtered);
		if(effectiveResult==null && status.reblog!=null)
			effectiveResult=FilterResult.getEffectiveResult(status.reblog.filtered);
		if(effectiveResult!=null){
			filterTitle=effectiveResult.filter.title;
			blurFiltered=effectiveResult.filter.filterAction==FilterAction.BLUR;
			filtered=!blurFiltered;
		}

		ArrayList<StatusDisplayItem> contentItems=items;
		ArrayList<StatusDisplayItem> cwParentItems=items;
		boolean needAddCWItems=false;
		if(filtered){
			SpoilerStatusDisplayItem spoilerItem=new SpoilerStatusDisplayItem(parentID, callbacks, context, context.getString(R.string.post_matches_filter_x, filterTitle), status, statusForContent, Type.FILTER_SPOILER, Status.SpoilerType.FILTER);
			contentItems.add(spoilerItem);
			contentItems=spoilerItem.contentItems;
			cwParentItems=contentItems;
		}
		if(!TextUtils.isEmpty(statusForContent.spoilerText)){
			SpoilerStatusDisplayItem spoilerItem=new SpoilerStatusDisplayItem(parentID, callbacks, context, null, status, statusForContent, Type.SPOILER, Status.SpoilerType.CONTENT_WARNING);
			contentItems.add(spoilerItem);
			contentItems=spoilerItem.contentItems;
			if(!GlobalUserPreferences.showCWs && !filtered){
				status.revealedSpoilers.add(Status.SpoilerType.CONTENT_WARNING);
			}
			needAddCWItems=status.revealedSpoilers.contains(Status.SpoilerType.CONTENT_WARNING);
		}

		if(!TextUtils.isEmpty(statusForContent.content)){
			SpannableStringBuilder parsedText=HtmlParser.parse(statusForContent.content, statusForContent.emojis, statusForContent.mentions, statusForContent.tags, accountID, statusForContent, context);
			if(filtered){
				HtmlParser.applyFilterHighlights(context, parsedText, status.filtered);
			}
			TextStatusDisplayItem text=new TextStatusDisplayItem(parentID, parsedText, callbacks, context, statusForContent, accountID);
			contentItems.add(text);
		}else if(header instanceof HeaderStatusDisplayItem hsdi){
			hsdi.needBottomPadding=true;
		}

		List<Attachment> imageAttachments=statusForContent.mediaAttachments.stream().filter(att->att.type.isImage()).collect(Collectors.toList());
		// MAMMUT: port from upstream master — previewless mode lists attachments instead of thumbnails
		boolean mediaPreview=(flags & FLAG_NO_MEDIA_PREVIEW)==0;
		if(mediaPreview && !imageAttachments.isEmpty()){
			PhotoLayoutHelper.TiledLayoutResult layout=PhotoLayoutHelper.processThumbs(imageAttachments);
			MediaGridStatusDisplayItem mediaGrid=new MediaGridStatusDisplayItem(parentID, callbacks, context, layout, imageAttachments, statusForContent);
			if((flags & FLAG_MEDIA_FORCE_HIDDEN)!=0){
				mediaGrid.sensitiveTitle=context.getString(R.string.media_hidden);
				mediaGrid.sensitiveRevealed=false;
			}else if(statusForContent.sensitive && !GlobalUserPreferences.hideSensitiveMedia){
				mediaGrid.sensitiveRevealed=true;
			}else if(blurFiltered && !statusForContent.sensitive){
				// MAMMUT: F2 — a Blur filter covers only the media; the post text stays readable.
				// The reveal state lives on Status.filterMediaRevealed, separate from sensitiveRevealed.
				mediaGrid.sensitiveTitle=context.getString(R.string.media_blurred_by_filter_x, filterTitle);
				mediaGrid.sensitiveRevealed=statusForContent.filterMediaRevealed;
				mediaGrid.filterBlur=true;
			}
			contentItems.add(mediaGrid);
		}
		if(!mediaPreview && !statusForContent.mediaAttachments.isEmpty())
			contentItems.add(new PreviewlessMediaGridStatusDisplayItem(parentID, callbacks, context, statusForContent.mediaAttachments, statusForContent));
		for(Attachment att:statusForContent.mediaAttachments){
			if(att.type==Attachment.Type.AUDIO){
				contentItems.add(new AudioStatusDisplayItem(parentID, callbacks, context, statusForContent, att));
			}else if(att.type==Attachment.Type.UNKNOWN){
				contentItems.add(new FileStatusDisplayItem(parentID, callbacks, context, accountID, att));
			}
		}
		if(statusForContent.poll!=null){
			buildPollItems(parentID, callbacks, context, statusForContent.poll, status, contentItems);
		}
		if((flags & FLAG_NO_LINK_CARD)==0 && statusForContent.card!=null && statusForContent.mediaAttachments.isEmpty() && TextUtils.isEmpty(statusForContent.spoilerText)){
			contentItems.add(new LinkCardStatusDisplayItem(parentID, callbacks, context, statusForContent, accountID));
		}
		if(statusForContent.quote!=null){
			if(statusForContent.quote.state==Quote.State.ACCEPTED){
				if(statusForContent.quote.quotedStatus!=null && (flags & FLAG_IS_QUOTE)==0){
					ArrayList<StatusDisplayItem> quoteItems=buildItems(callbacks, context, statusForContent.quote.quotedStatus, accountID, parentObject, knownAccounts, FLAG_NO_FOOTER | FLAG_NO_IN_REPLY_TO |FLAG_IS_QUOTE);
					for(StatusDisplayItem item:quoteItems){
						item.isQuote=true;
						if(item instanceof SpoilerStatusDisplayItem spoiler){
							for(StatusDisplayItem subItem:spoiler.contentItems){
								subItem.isQuote=true;
							}
						}
					}
					contentItems.addAll(quoteItems);
				}else if((flags & FLAG_IS_QUOTE)!=0){
					String statusID;
					if(statusForContent.quote.quotedStatus!=null)
						statusID=statusForContent.quote.quotedStatus.id;
					else
						statusID=statusForContent.quote.quotedStatusId;
					contentItems.add(new NestedQuoteStatusDisplayItem(parentID, callbacks, context, statusID, statusForContent.quote));
				}
			}else if((flags & FLAG_IS_QUOTE)!=0){
				contentItems.add(new NestedQuoteStatusDisplayItem(parentID, callbacks, context, null, statusForContent.quote));
			}else{
				contentItems.add(new QuoteErrorStatusDisplayItem(parentID, callbacks, context, statusForContent.quote.state));
			}
		}
		if((flags & (FLAG_IS_QUOTE | FLAG_IS_FOR_QUOTE))==0 && FediScrobbleClient.isStatusEligibleForPostPill(statusForContent)){
			FediScrobbleClient.ProfileTarget fsTarget=FediScrobbleClient.discoverProfileTarget(
					statusForContent.account,
					GlobalUserPreferences.fediScrobbleUrl,
					GlobalUserPreferences.fediScrobbleRequireVerified
			);
			if(fsTarget!=null){
				contentItems.add(new FediScrobblePillStatusDisplayItem(parentID, callbacks, context, statusForContent, accountID, fsTarget));
			}
		}
		if(needAddCWItems){
			cwParentItems.addAll(contentItems);
		}
		if((flags & FLAG_NO_FOOTER)==0){
			FooterStatusDisplayItem footer=new FooterStatusDisplayItem(parentID, callbacks, context, statusForContent, accountID);
			footer.hideCounts=hideCounts;
			items.add(footer);
			if(status.hasGapAfter && !(callbacks instanceof ThreadFragment))
				items.add(new GapStatusDisplayItem(parentID, callbacks, context));
		}
		int i=1;
		// MAMMUT: the display setting makes every status layout full width, which is the
		// same geometry the conversation screen has always used.
		boolean fullWidth=(flags & FLAG_FULL_WIDTH)!=0 || GlobalUserPreferences.fullWidthPosts;
		for(StatusDisplayItem item:items){
			item.fullWidth=fullWidth;
			item.index=i++;
		}
		if(items!=contentItems){
			for(StatusDisplayItem item:contentItems){
				item.fullWidth=fullWidth;
				item.index=i++;
			}
		}
		return items;
	}

	public static void buildPollItems(String parentID, Callbacks callbacks, Context context, Poll poll, Status status, List<StatusDisplayItem> items){
		int i=0;
		for(Poll.Option opt:poll.options){
			items.add(new PollOptionStatusDisplayItem(parentID, poll, i, callbacks, context, status));
			i++;
		}
		items.add(new PollFooterStatusDisplayItem(parentID, callbacks, context, poll, status));
	}

	@Nullable
	static View.OnClickListener buildAccountProfileClickListener(String accountID, @Nullable Account account, @Nullable Context fallbackContext){
		if(account==null)
			return null;
		return v->{
			Activity activity=unwrapActivity(v!=null ? v.getContext() : null);
			if(activity==null)
				activity=unwrapActivity(fallbackContext);
			if(activity==null)
				return;
			Bundle args=new Bundle();
			args.putString("account", accountID);
			args.putParcelable("profileAccount", Parcels.wrap(account));
			Nav.go(activity, ProfileFragment.class, args);
		};
	}

	@Nullable
	static Activity unwrapActivity(@Nullable Context ctx){
		while(ctx!=null){
			if(ctx instanceof Activity activity)
				return activity;
			if(ctx instanceof ContextWrapper wrapper)
				ctx=wrapper.getBaseContext();
			else
				return null;
		}
		return null;
	}

	public enum Type{
		HEADER,
		REBLOG_OR_REPLY_LINE,
		TEXT,
		AUDIO,
		POLL_OPTION,
		POLL_FOOTER,
		CARD_LARGE,
		CARD_COMPACT,
		FOOTER,
		ACCOUNT,
		HASHTAG,
		GAP,
		EXTENDED_FOOTER,
		MEDIA_GRID,
		// MAMMUT: port from upstream master
		PREVIEWLESS_MEDIA_GRID,
		FILE,
		SPOILER,
		SECTION_HEADER,
		HEADER_CHECKABLE,
		NOTIFICATION_HEADER,
		FILTER_SPOILER,
		INLINE_STATUS,
		NOTIFICATION_WITH_BUTTON,
		FOLLOW_REQUEST_ACTIONS,
		HEADER_COMPACT,
		QUOTE_ERROR,
		NESTED_QUOTE,
		// MOSHIDON:
		DUMMY,
		EMOJI_REACTIONS,
		// MAMMUT: Catch up bounded reading view (docs/CATCH-UP-SPEC.md)
		CATCH_UP_HEADER,
		CATCH_UP_FOOTER,
		CATCH_UP_PROGRESS,
		CATCH_UP_TIMESTAMP,
		// MAMMUT: Reading Room unroll mode (docs/READING-ROOM-SPEC.md §5)
		UNROLL_MARKER,
		UNROLL_FOOTER,
		// MAMMUT: FediScrobble post-time listening pill
		FEDISCROBBLE_PILL,
		// MAMMUT: Top Links in Home digest view
		TOP_LINK_HEADER,
		TOP_LINK_EXPAND,
		TOP_LINK_SECTION_HEADER,
		TOP_LINK_DIVIDER,
		// MAMMUT: Direct Messages conversation with null lastStatus
		DELETED_CONVERSATION,
		// MAMMUT: Server announcement header with inline Mark as read action
		ANNOUNCEMENT_HEADER
	}

	public static abstract class Holder<T> extends BindableViewHolder<T> implements UsableRecyclerView.DisableableClickable{
		/** MAMMUT: whether this row's layout spans the full width (no avatar gutter). */
		public boolean isFullWidth(){
			return item instanceof StatusDisplayItem sdi && sdi.fullWidth;
		}

		public Holder(View itemView){
			super(itemView);
		}

		public Holder(Context context, int layout, ViewGroup parent){
			super(context, layout, parent);
		}

		public String getItemID(){
			return item instanceof StatusDisplayItem sdi ? sdi.parentID : null;
		}

		@Override
		public void onClick(){
			if(item instanceof StatusDisplayItem sdi)
				sdi.callbacks.onItemClick(sdi.parentID);
		}

		@Override
		public void onClick(float x, float y){
			if(item instanceof StatusDisplayItem sdi && sdi.isQuote){
				int quoteLeft, quoteRight;
				if(sdi.fullWidth){
					quoteLeft=V.dp(16);
					quoteRight=itemView.getWidth()-V.dp(16);
				}else if(itemView.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL){
					quoteLeft=V.dp(16);
					quoteRight=itemView.getWidth()-V.dp(48+16);
				}else{
					quoteLeft=V.dp(48+16);
					quoteRight=itemView.getWidth()-V.dp(16);
				}
				if(x<quoteRight && x>quoteLeft){
					sdi.callbacks.onItemClick(sdi.parentID, true);
					return;
				}
			}
			UsableRecyclerView.DisableableClickable.super.onClick(x, y);
		}

		@Override
		public boolean isEnabled(){
			return item instanceof StatusDisplayItem sdi && sdi.callbacks.isItemEnabled(sdi);
		}
	}

	public interface Callbacks extends PhotoViewerHost{
		// MAMMUT: phase 2 port from upstream master — collapsible long posts
		default void onEnableExpandable(TextStatusDisplayItem.Holder holder, boolean expandable) {}
		default void onToggleExpanded(Status status, String itemID) {}
		default void onToggleExpanded(TextStatusDisplayItem.Holder holder) {
			TextStatusDisplayItem item=holder.getItem();
			if(item!=null)
				onToggleExpanded(item.status, holder.getItemID());
		}
		void onItemClick(String parentID);
		void onItemClick(String parentID, boolean quote);
		boolean isItemEnabled(StatusDisplayItem item);
		TypedObjectPool<MediaGridStatusDisplayItem.GridItemType, MediaAttachmentViewController> getAttachmentViewsPool();
		void retryFailedImages();
		void onPollOptionClick(PollOptionStatusDisplayItem.Holder holder);
		void onPollToggleResultsClick(PollFooterStatusDisplayItem.Holder holder);
		void onPollVoteButtonClick(PollFooterStatusDisplayItem.Holder holder);
		void onRevealSpoilerClick(SpoilerStatusDisplayItem.Holder holder);
		void onGapClick(GapStatusDisplayItem.Holder item);
		Relationship getRelationship(String id);
		void putRelationship(String id, Relationship rel);
		void togglePostTranslation(Status status, String itemID);
		void maybeShowPreReplySheet(Status status, Runnable proceed);
	}

	public static class NoOpCallbacks implements Callbacks{
		private Context context;
		private TypedObjectPool<MediaGridStatusDisplayItem.GridItemType, MediaAttachmentViewController> attachmentViewsPool=new TypedObjectPool<>(type->new MediaAttachmentViewController(context, type));

		public NoOpCallbacks(Context context){
			this.context=context;
		}

		@Override
		public void onItemClick(String parentID){

		}

		@Override
		public void onItemClick(String parentID, boolean quote){

		}

		@Override
		public boolean isItemEnabled(StatusDisplayItem item){
			return false;
		}

		@Override
		public TypedObjectPool<MediaGridStatusDisplayItem.GridItemType, MediaAttachmentViewController> getAttachmentViewsPool(){
			return attachmentViewsPool;
		}

		@Override
		public void retryFailedImages(){

		}

		@Override
		public void onPollOptionClick(PollOptionStatusDisplayItem.Holder holder){

		}

		@Override
		public void onPollToggleResultsClick(PollFooterStatusDisplayItem.Holder holder){

		}

		@Override
		public void onPollVoteButtonClick(PollFooterStatusDisplayItem.Holder holder){

		}

		@Override
		public void onRevealSpoilerClick(SpoilerStatusDisplayItem.Holder holder){

		}

		@Override
		public void onGapClick(GapStatusDisplayItem.Holder item){

		}

		@Override
		public Relationship getRelationship(String id){
			return null;
		}

		@Override
		public void putRelationship(String id, Relationship rel){

		}

		@Override
		public void togglePostTranslation(Status status, String itemID){

		}

		@Override
		public void maybeShowPreReplySheet(Status status, Runnable proceed){

		}

		@Override
		public void openPhotoViewer(String parentID, Status status, int attachmentIndex, MediaGridStatusDisplayItem.Holder gridHolder){

		}
	}
}
