package org.joinmastodon.android.ui.viewholders;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.ReadLaterClient;
import org.joinmastodon.android.fragments.ProfileFragment;
import org.joinmastodon.android.model.Card;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.viewmodel.CardViewModel;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.ReadLaterActions;
import org.joinmastodon.android.ui.TopLinksGrouping;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.drawables.BlurhashCrossfadeDrawable;
import org.joinmastodon.android.ui.drawables.QuoteCardDrawable;
import org.joinmastodon.android.ui.text.HtmlParser;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.parceler.Parcels;

import java.util.Objects;

import me.grishka.appkit.Nav;
import me.grishka.appkit.imageloader.ImageLoaderViewHolder;
import me.grishka.appkit.utils.V;

public class LinkCardHolder<T extends LinkCardHolder.LinkCardProvider> extends StatusDisplayItem.Holder<T> implements ImageLoaderViewHolder{
	private final TextView title, description, domain, timestamp, authorBefore, authorAfter, authorName;
	private final ImageView photo, authorAva;
	private BlurhashCrossfadeDrawable crossfadeDrawable=new BlurhashCrossfadeDrawable();
	private boolean didClear;
	private final View inner, authorFooter, authorChip;
	private final ImageButton readLaterBtn;
	private final boolean isLarge;
	private final Drawable logoIcon;
	private final QuoteCardDrawable defaultCardSurface;
	private final String accountID;
	private Activity activity;
	private boolean tryResolving=true;
	private boolean elevatedInnerSurface=false;

	public LinkCardHolder(Activity context, ViewGroup parent, boolean isLarge, String accountID){
		super(context, isLarge ? R.layout.display_item_link_card : R.layout.display_item_link_card_compact, parent);
		this.isLarge=isLarge;
		this.accountID=accountID;
		activity=context;
		title=findViewById(R.id.title);
		description=findViewById(R.id.description);
		domain=findViewById(R.id.domain);
		timestamp=findViewById(R.id.timestamp);
		photo=findViewById(R.id.photo);
		inner=findViewById(R.id.inner);
		authorBefore=findViewById(R.id.author_before);
		authorAfter=findViewById(R.id.author_after);
		authorName=findViewById(R.id.author_name);
		authorAva=findViewById(R.id.author_ava);
		authorChip=findViewById(R.id.author_chip);
		authorFooter=findViewById(R.id.author_footer);
		readLaterBtn=findViewById(R.id.read_later_btn);
		if(readLaterBtn!=null)
			readLaterBtn.setOnClickListener(this::onReadLaterClick);

		defaultCardSurface=new QuoteCardDrawable(context, false);
		defaultCardSurface.setAccentEnabled(false);

		inner.setOnClickListener(this::onClick);
		inner.setBackground(defaultCardSurface);
		inner.setOutlineProvider(OutlineProviders.roundedRect(QuoteCardDrawable.CORNER_RADIUS_DP));
		inner.setClipToOutline(true);
		if(!isLarge){
			photo.setOutlineProvider(OutlineProviders.roundedRect(10));
		}else{
			photo.setOutlineProvider(OutlineProviders.topRoundedRect(QuoteCardDrawable.CORNER_RADIUS_DP-1));
		}
		photo.setClipToOutline(true);
		authorAva.setOutlineProvider(OutlineProviders.roundedRect(4));
		authorAva.setClipToOutline(true);
		authorChip.setOnClickListener(this::onAuthorChipClick);

		logoIcon=context.getResources().getDrawable(R.drawable.ic_ntf_logo, context.getTheme()).mutate();
		logoIcon.setBounds(0, 0, V.dp(15), V.dp(15));
	}

	@SuppressLint("SetTextI18n")
	@Override
	public void onBind(T item){
		CardViewModel cardVM=item.getCard();
		Card card=cardVM.card;
		title.setText(card.title);
		if(description!=null){
			description.setText(card.description);
			description.setVisibility(TextUtils.isEmpty(card.description) ? View.GONE : View.VISIBLE);
		}
		String cardDomain=HtmlParser.normalizeDomain(Objects.requireNonNull(Uri.parse(card.url).getHost()));
		domain.setText(TextUtils.isEmpty(card.providerName) ? cardDomain : card.providerName);
		String authorName=card.authors!=null && !card.authors.isEmpty() ? card.authors.get(0).name : card.authorName;

		if(cardVM.parsedAuthorName!=null){
			authorFooter.setVisibility(View.VISIBLE);
			authorChip.setVisibility(View.VISIBLE);
			authorBefore.setVisibility(View.VISIBLE);
			String[] authorParts=itemView.getContext().getString(R.string.article_by_author, "{author}").split("\\{author\\}");
			String before=authorParts.length>0 ? authorParts[0].trim() : "";
			String after=authorParts.length>1 ? authorParts[1].trim() : "";
			authorBefore.setText(before);
			if(TextUtils.isEmpty(after)){
				authorAfter.setVisibility(View.GONE);
			}else{
				authorAfter.setVisibility(View.VISIBLE);
				authorAfter.setText(after);
			}
			this.authorName.setText(cardVM.parsedAuthorName);
			authorBefore.setCompoundDrawablesRelative(logoIcon, null, null, null);
		}else if(!TextUtils.isEmpty(authorName)){
			authorFooter.setVisibility(View.VISIBLE);
			authorBefore.setVisibility(View.VISIBLE);
			authorBefore.setCompoundDrawables(null, null, null, null);
			authorChip.setVisibility(View.GONE);
			authorAfter.setVisibility(View.GONE);
			authorBefore.setText(itemView.getContext().getString(R.string.article_by_author, authorName));
		}else{
			authorFooter.setVisibility(View.GONE);
		}

		if(card.publishedAt!=null){
			timestamp.setVisibility(View.VISIBLE);
			timestamp.setText(" · "+UiUtils.formatRelativeTimestamp(itemView.getContext(), card.publishedAt));
		}else{
			timestamp.setVisibility(View.GONE);
		}

		photo.setImageDrawable(null);
		if(cardVM.imageRequest!=null){
			photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
			photo.setBackground(null);
			photo.setImageTintList(null);
			crossfadeDrawable.setSize(card.width, card.height);
			crossfadeDrawable.setBlurhashDrawable(card.blurhashPlaceholder);
			crossfadeDrawable.setCrossfadeAlpha(0f);
			photo.setImageDrawable(null);
			photo.setImageDrawable(crossfadeDrawable);
			didClear=false;
		}else{
			int surface=UiUtils.getThemeColor(itemView.getContext(), R.attr.colorM3Surface);
			int surfaceVariant=UiUtils.getThemeColor(itemView.getContext(), R.attr.colorM3SurfaceVariant);
			int accent=UiUtils.getThemeColor(itemView.getContext(), R.attr.colorM3Secondary);
			int placeholderBg=QuoteCardDrawable.computeFillColor(surface, surfaceVariant, accent, UiUtils.isDarkTheme());
			photo.setBackgroundColor(placeholderBg);
			int outlineColor=UiUtils.getThemeColor(itemView.getContext(), R.attr.colorM3Outline);
			photo.setImageTintList(ColorStateList.valueOf((outlineColor & 0x00FFFFFF) | 0x99000000));
			photo.setScaleType(ImageView.ScaleType.CENTER);
			photo.setImageResource(R.drawable.ic_feed_48px);
		}
		bindReadLaterButton();
	}

	private void bindReadLaterButton(){
		if(readLaterBtn==null)
			return;
		Card card=item!=null ? item.getCard().card : null;
		boolean show=GlobalUserPreferences.readLaterShowCardButton
				&& ReadLaterClient.isConfigured()
				&& card!=null
				&& !TextUtils.isEmpty(card.url);
		if(!show){
			readLaterBtn.setVisibility(View.GONE);
			return;
		}
		readLaterBtn.setVisibility(View.VISIBLE);
		TopLinksGrouping.CanonicalUrl canonical=TopLinksGrouping.canonicalizeUrl(card.url);
		String key=canonical!=null ? canonical.canonicalKey : card.url.trim();
		boolean inFlight=ReadLaterClient.isInFlight(key);
		boolean saved=ReadLaterClient.isSavedInSession(key);
		readLaterBtn.setImageResource(saved
				? R.drawable.ic_fluent_checkmark_circle_20_regular
				: R.drawable.ic_fluent_reading_list_add_20_regular);
		int tintAttr=saved ? R.attr.colorM3Primary : R.attr.colorM3Outline;
		readLaterBtn.setImageTintList(ColorStateList.valueOf(UiUtils.getThemeColor(itemView.getContext(), tintAttr)));
		readLaterBtn.setAlpha(inFlight ? 0.45f : 1f);
		readLaterBtn.setEnabled(!inFlight);
		String serviceName=ReadLaterActions.serviceDisplayName(itemView.getContext(), GlobalUserPreferences.readLaterService);
		readLaterBtn.setContentDescription(itemView.getContext().getString(
				saved ? R.string.read_later_saved_card_desc : R.string.read_later_save_card_desc,
				serviceName));
	}

	@Override
	public void setImage(int index, Drawable drawable){
		if(index==0){
			crossfadeDrawable.setImageDrawable(drawable);
			if(didClear)
				crossfadeDrawable.animateAlpha(0f);
			CardViewModel card=item.getCard();
			// Make sure the image is not stretched if the server returned wrong dimensions
			if(drawable!=null && (drawable.getIntrinsicWidth()!=card.card.width || drawable.getIntrinsicHeight()!=card.card.height)){
				photo.setImageDrawable(null);
				photo.setImageDrawable(crossfadeDrawable);
			}
		}else if(index==1){
			authorAva.setImageDrawable(drawable);
		}else{
			item.getCard().authorNameEmojiHelper.setImageDrawable(index-2, drawable);
			authorName.invalidate();
		}
	}

	@Override
	public void clearImage(int index){
		if(index==0){
			crossfadeDrawable.setCrossfadeAlpha(1f);
			didClear=true;
		}else{
			setImage(index, null);
		}
	}

	public void setTryResolving(boolean tryResolving){
		this.tryResolving=tryResolving;
	}

	public void setElevatedInnerSurface(boolean elevated){
		if(this.elevatedInnerSurface==elevated)
			return;
		this.elevatedInnerSurface=elevated;
		if(elevated){
			inner.setBackgroundResource(R.drawable.bg_top_link_article_card);
			inner.setForeground(itemView.getContext().getDrawable(R.drawable.fg_top_link_article_card));
		}else{
			inner.setBackground(defaultCardSurface);
			inner.setForeground(itemView.getContext().getDrawable(R.drawable.fg_link_card));
		}
	}

	private void onClick(View v){
		CardViewModel card=item.getCard();
		if(tryResolving)
			UiUtils.openURL(activity, accountID, card.card.url, card.parentObject);
		else
			UiUtils.launchWebBrowser(activity, card.card.url);
	}

	private void onAuthorChipClick(View v){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("profileAccount", Parcels.wrap(item.getCard().getAuthorAccount()));
		Nav.go(activity, ProfileFragment.class, args);
	}

	private void onReadLaterClick(View v){
		if(item==null)
			return;
		final T boundItem=item;
		ReadLaterActions.saveFromCard(
				activity,
				accountID,
				boundItem.getCard().card,
				boundItem.getReadLaterStatus(),
				()->{
					if(this.item==boundItem)
						bindReadLaterButton();
				});
	}

	public interface LinkCardProvider{
		CardViewModel getCard();

		default Status getReadLaterStatus(){
			Object parent=getCard().parentObject;
			return parent instanceof Status s ? s : null;
		}
	}
}
