package org.joinmastodon.android.ui.displayitems;

import android.app.Activity;
import android.content.Context;
import android.view.ViewGroup;

import org.joinmastodon.android.model.Card;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.viewmodel.CardViewModel;
import org.joinmastodon.android.ui.viewholders.LinkCardHolder;

import androidx.annotation.Nullable;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.utils.V;

public class LinkCardStatusDisplayItem extends StatusDisplayItem implements LinkCardHolder.LinkCardProvider{
	/** MAMMUT: leading inset override for hosts without an avatar column (Catch up cards). */
	public int leadingInsetPx=-1;
	/** MAMMUT: render the link preview on a distinct inner surface when hosted inside a Top Links card. */
	public boolean elevatedInnerSurface;
	/** MAMMUT: bypass Mastodon ActivityPub search resolution for known external digest URLs. */
	public boolean openDirectInBrowser;
	/** MAMMUT: optional owning Status used by the quick-save read-later button when {@code status} itself is null. */
	@Nullable
	public Status readLaterStatus;
	private final Card card;
	@Nullable
	private final Status status;
	private final CardViewModel cardViewModel;

	public LinkCardStatusDisplayItem(String parentID, Callbacks callbacks, Context context, Status status, String accountID){
		this(parentID, callbacks, context, status.card, status, accountID);
	}

	public LinkCardStatusDisplayItem(String parentID, Callbacks callbacks, Context context, Card card, @Nullable Status status, String accountID){
		super(parentID, callbacks, context);
		this.card=card;
		this.status=status;
		int size=shouldUseLargeCard() ? 1000 : 192;
		cardViewModel=new CardViewModel(card, size, size, status, accountID);
	}

	private boolean shouldUseLargeCard(){
		return card.type==Card.Type.VIDEO || (card.image!=null && card.width>card.height);
	}

	@Override
	public Type getType(){
		return shouldUseLargeCard() ? Type.CARD_LARGE : Type.CARD_COMPACT;
	}

	@Override
	public int getImageCount(){
		return cardViewModel.getImageCount();
	}

	@Override
	public ImageLoaderRequest getImageRequest(int index){
		return cardViewModel.getImageRequest(index);
	}

	@Override
	public CardViewModel getCard(){
		return cardViewModel;
	}

	@Override
	public Status getReadLaterStatus(){
		return status!=null ? status : readLaterStatus;
	}

	public static class Holder extends LinkCardHolder<LinkCardStatusDisplayItem>{

		public Holder(Activity context, ViewGroup parent, boolean isLarge, String accountID){
			super(context, parent, isLarge, accountID);
		}

		@Override
		public void onBind(LinkCardStatusDisplayItem item){
			super.onBind(item);
			setTryResolving(!item.openDirectInBrowser);
			setElevatedInnerSurface(item.elevatedInnerSurface);
			int leading=item.leadingInsetPx>=0 ? item.leadingInsetPx : V.dp(item.fullWidth ? 16 : 64);
			itemView.setPaddingRelative(leading, (item.status!=null && item.status.poll!=null) ? V.dp(12) : 0, itemView.getPaddingEnd(), itemView.getPaddingBottom());
		}
	}
}
