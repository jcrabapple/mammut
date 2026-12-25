package org.joinmastodon.android.ui.displayitems;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.util.Pair;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.model.Attachment;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.Translation;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.PhotoLayoutHelper;
import org.joinmastodon.android.ui.drawables.SpoilerStripesDrawable;
import org.joinmastodon.android.ui.photoviewer.AltTextSheet;
import org.joinmastodon.android.ui.utils.MediaAttachmentViewController;
import org.joinmastodon.android.ui.views.FrameLayoutThatOnlyMeasuresFirstChild;
import org.joinmastodon.android.ui.views.MaxWidthFrameLayout;
import org.joinmastodon.android.ui.views.MediaGridLayout;
import org.joinmastodon.android.utils.TypedObjectPool;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import me.grishka.appkit.imageloader.ImageLoaderViewHolder;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

public class MediaGridStatusDisplayItem extends StatusDisplayItem{
	private static final String TAG="MediaGridDisplayItem";

	private final PhotoLayoutHelper.TiledLayoutResult tiledLayout;
	private final TypedObjectPool<GridItemType, MediaAttachmentViewController> viewPool;
	private final List<Attachment> attachments;
	private final Map<String, Pair<String, String>> translatedAttachments = new HashMap<>();
	private final ArrayList<ImageLoaderRequest> requests=new ArrayList<>();
	public final Status status;
	/** MAMMUT: extra top padding for callers that render a post without a header row (Catch up). */
	public int extraTopSpacingPx;
	/** MAMMUT: show the description regardless of the global toggle. Catch up is a reading mode. */
	public boolean forceInlineAlt;
	/** MAMMUT: leading inset override; negative keeps the ordinary header-aware padding. */
	public int leadingInsetPx=-1;
	public boolean sensitiveRevealed;
	public String sensitiveTitle;
	// MAMMUT: F2 — true when the cover is a Blur filter cover rather than a sensitive-media cover,
	// so revealing it persists to Status.filterMediaRevealed instead of touching sensitive state
	public boolean filterBlur;

	public MediaGridStatusDisplayItem(String parentID, Callbacks callbacks, Context context, PhotoLayoutHelper.TiledLayoutResult tiledLayout, List<Attachment> attachments, Status status){
		super(parentID, callbacks, context);
		this.tiledLayout=tiledLayout;
		this.viewPool=callbacks.getAttachmentViewsPool();
		this.attachments=attachments;
		this.status=status;
		sensitiveRevealed=!status.sensitive;
		for(Attachment att:attachments){
			requests.add(new UrlImageLoaderRequest(switch(att.type){
				case IMAGE -> att.url;
				case VIDEO, GIFV -> att.previewUrl;
				default -> throw new IllegalStateException("Unexpected value: "+att.type);
			}, 1000, 1000));
		}
	}

	@Override
	public Type getType(){
		return Type.MEDIA_GRID;
	}

	@Override
	public int getImageCount(){
		return requests.size();
	}

	@Override
	public ImageLoaderRequest getImageRequest(int index){
		return requests.get(index);
	}

	public enum GridItemType{
		PHOTO,
		VIDEO,
		GIFV
	}

	static int computeCaptionTextWidth(int parentWidth, int displayWidth, int wrapperHorizontalPadding, int captionHorizontalPadding){
		int containerWidth=parentWidth>0 ? parentWidth : displayWidth;
		if(containerWidth<=0)
			return 0;
		int width=containerWidth-Math.max(0, wrapperHorizontalPadding)-Math.max(0, captionHorizontalPadding);
		return Math.max(0, width);
	}

	static boolean shouldShowCaptionIndexLabel(int totalAttachments){
		return totalAttachments>1;
	}

	static boolean shouldShowCaptionDivider(int renderedBandCount){
		return renderedBandCount>0;
	}

	static String formatCaptionIndexLabel(String formatPattern, int attachmentIndex, int totalAttachments){
		if(formatPattern==null || !shouldShowCaptionIndexLabel(totalAttachments) || attachmentIndex<0 || attachmentIndex>=totalAttachments)
			return null;
		return String.format(Locale.getDefault(), formatPattern, attachmentIndex+1);
	}

	public static class Holder extends StatusDisplayItem.Holder<MediaGridStatusDisplayItem> implements ImageLoaderViewHolder{
		private final Activity activity;
		private final ViewGroup recyclerParent;
		private final FrameLayout wrapper;
		private final LinearLayout content;
		// MAMMUT: G14 — the grid + overlays keep their exact original structure, just reparented
		// into this container so the caption track can hang below them as a sibling
		private final FrameLayout gridContainer;
		private final MediaGridLayout layout;
		private final LinearLayout captions;
		private final View.OnClickListener clickListener=this::onViewClick, altTextClickListener=this::onAltTextClick;
		private final ArrayList<MediaAttachmentViewController> controllers=new ArrayList<>();

		private final MaxWidthFrameLayout overlays;

		private final View sensitiveOverlay;
		private final LayerDrawable sensitiveOverlayBG;
		private static final ColorDrawable drawableForWhenThereIsNoBlurhash=new ColorDrawable(0xffffffff);
		private final TextView hideSensitiveButton;
		private final TextView sensitiveText;
		private boolean thereAreFailedImages;

		public Holder(Activity activity, ViewGroup parent){
			super(new FrameLayoutThatOnlyMeasuresFirstChild(activity));
			this.activity=activity;
			this.recyclerParent=parent;
			wrapper=(FrameLayout)itemView;
			content=new LinearLayout(activity);
			content.setOrientation(LinearLayout.VERTICAL);
			wrapper.addView(content);
			wrapper.setClipToPadding(false);

			// MAMMUT: gridContainer must measure only its first child (MediaGridLayout) so
			// sensitiveOverlay's BlurHashDrawable background (whose intrinsic height is the
			// attachment's raw pixel height) cannot stretch the card taller than the media grid.
			gridContainer=new FrameLayoutThatOnlyMeasuresFirstChild(activity);
			content.addView(gridContainer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

			layout=new MediaGridLayout(activity);
			// A tiled layout narrower than the available width must sit in the middle of
			// the card, not against its left edge.
			gridContainer.addView(layout, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));

			overlays=new MaxWidthFrameLayout(activity);
			overlays.setMaxWidth(V.dp(MediaGridLayout.MAX_WIDTH));
			gridContainer.addView(overlays, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));

			// MAMMUT: alt_text_badge.xml is a container now, so this pill has its own layout
			hideSensitiveButton=(TextView) activity.getLayoutInflater().inflate(R.layout.media_grid_badge, overlays, false);
			hideSensitiveButton.setText(R.string.hide);
			FrameLayout.LayoutParams lp;
			overlays.addView(hideSensitiveButton, lp=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.BOTTOM));
			int margin=V.dp(8);
			lp.setMargins(margin, margin, margin, margin);

			activity.getLayoutInflater().inflate(R.layout.overlay_image_sensitive, overlays);
			sensitiveOverlay=findViewById(R.id.sensitive_overlay);
			sensitiveOverlayBG=(LayerDrawable) sensitiveOverlay.getBackground().mutate();
			sensitiveOverlayBG.setDrawableByLayerId(R.id.left_drawable, new SpoilerStripesDrawable(false));
			sensitiveOverlayBG.setDrawableByLayerId(R.id.right_drawable, new SpoilerStripesDrawable(true));
			sensitiveOverlay.setBackground(sensitiveOverlayBG);
			sensitiveOverlay.setOnClickListener(v->revealSensitive());
			sensitiveOverlay.setOutlineProvider(OutlineProviders.roundedRect(8));
			sensitiveOverlay.setClipToOutline(true);
			hideSensitiveButton.setOnClickListener(v->hideSensitive());

			sensitiveText=findViewById(R.id.sensitive_text);

			// MAMMUT: G14 — caption track container; stays GONE unless inline alt text is on and
			// at least one attachment has a description, so toggle-off is byte-identical
			captions=new LinearLayout(activity);
			captions.setOrientation(LinearLayout.VERTICAL);
			captions.setVisibility(View.GONE);
			content.addView(captions, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}

		@Override
		public void onBind(MediaGridStatusDisplayItem item){
			thereAreFailedImages=false;
			int leading=item.leadingInsetPx>=0 ? item.leadingInsetPx : V.dp(item.fullWidth ? 16 : 64);
			wrapper.setPaddingRelative(leading, item.extraTopSpacingPx, V.dp(16), V.dp(8));

			layout.setTiledLayout(item.tiledLayout);
			for(MediaAttachmentViewController c:controllers){
				item.viewPool.reuse(c.type, c);
			}
			layout.removeAllViews();
			controllers.clear();
			int i=0;
			for(Attachment att:item.attachments){
				MediaAttachmentViewController c=item.viewPool.obtain(switch(att.type){
					case IMAGE -> GridItemType.PHOTO;
					case VIDEO -> GridItemType.VIDEO;
					case GIFV -> GridItemType.GIFV;
					default -> throw new IllegalStateException("Unexpected value: "+att.type);
				});
				if(c.view.getLayoutParams()==null)
					c.view.setLayoutParams(new MediaGridLayout.LayoutParams(item.tiledLayout.tiles[i]));
				else
					((MediaGridLayout.LayoutParams) c.view.getLayoutParams()).tile=item.tiledLayout.tiles[i];
				layout.addView(c.view);
				c.view.setOnClickListener(clickListener);
				c.view.setTag(i);
				if(c.altButton!=null){
					c.altButton.setOnClickListener(altTextClickListener);
					c.altButton.setTag(i);
					c.altButton.setAlpha(1f);
				}
				// MAMMUT: phase 2 port from upstream master
				if(c.noAltButton!=null){
					c.noAltButton.setOnClickListener(altTextClickListener);
					c.noAltButton.setTag(i);
					c.noAltButton.setAlpha(1f);
				}
				controllers.add(c);

				if (item.status.translation!=null && item.status.translation.mediaAttachments!=null){
					if(item.status.translationState==Status.TranslationState.SHOWN){
						if(!item.translatedAttachments.containsKey(att.id)){
							Optional<Translation.MediaAttachment> translatedAttachment=Arrays.stream(item.status.translation.mediaAttachments).filter(mediaAttachment->mediaAttachment.id.equals(att.id)).findFirst();
							translatedAttachment.ifPresent(mediaAttachment->{
								item.translatedAttachments.put(mediaAttachment.id, new Pair<>(att.description, mediaAttachment.description));
								att.description=mediaAttachment.description;
							});
						}else{
							//SAFETY: must be non-null, as we check if the map contains the attachment before
							att.description=Objects.requireNonNull(item.translatedAttachments.get(att.id)).second;
						}
					}else{
						if (item.translatedAttachments.containsKey(att.id)) {
							att.description=Objects.requireNonNull(item.translatedAttachments.get(att.id)).first;
						}
					}
				}
				c.bind(att, item.status, item.forceInlineAlt || GlobalUserPreferences.showInlineAltText);
				i++;
			}

			if(!item.sensitiveRevealed){
				sensitiveOverlay.setVisibility(View.VISIBLE);
				layout.setVisibility(View.INVISIBLE);
				updateBlurhashInSensitiveOverlay();
			}else{
				sensitiveOverlay.setVisibility(View.GONE);
				layout.setVisibility(View.VISIBLE);
			}
			hideSensitiveButton.setVisibility(item.status.sensitive ? View.VISIBLE : View.GONE);
			if(!TextUtils.isEmpty(item.sensitiveTitle))
				sensitiveText.setText(item.sensitiveTitle);
			else
				sensitiveText.setText(R.string.sensitive_content_explain);
			bindCaptionTrack();
		}

		@Override
		public void setImage(int index, Drawable drawable){
			if(index<controllers.size())
				controllers.get(index).setImage(drawable);
		}

		@Override
		public void clearImage(int index){
			if(index<controllers.size())
				controllers.get(index).clearImage();
		}

		@Override
		public void onImageLoadingFailed(int index, Throwable error){
			if(index<controllers.size()){
				controllers.get(index).showFailedOverlay();
				thereAreFailedImages=true;
			}
		}

		private void onViewClick(View v){
			int index=(Integer)v.getTag();
			item.callbacks.openPhotoViewer(item.parentID, item.status, index, this);
			if(thereAreFailedImages){
				for(MediaAttachmentViewController controller:controllers){
					if(controller.isFailedOverlayShown()){
						controller.clearImage();
					}
				}
				item.callbacks.retryFailedImages();
			}
		}

		private void onAltTextClick(View v){
			int index=(Integer)v.getTag();
			Attachment att=item.attachments.get(index);
			new AltTextSheet(v.getContext(), att).show();
		}

		public MediaAttachmentViewController getViewController(int index){
			return controllers.get(index);
		}

		public void setClipChildren(boolean clip){
			layout.setClipChildren(clip);
			gridContainer.setClipChildren(clip);
			wrapper.setClipChildren(clip);
		}

		private void updateBlurhashInSensitiveOverlay(){
			Drawable d=item.attachments.get(0).blurhashPlaceholder;
			sensitiveOverlayBG.setDrawableByLayerId(R.id.blurhash, d==null ? drawableForWhenThereIsNoBlurhash : d.mutate());
		}

		private void revealSensitive(){
			if(item.sensitiveRevealed)
				return;
			item.sensitiveRevealed=true;
			if(item.filterBlur)
				item.status.filterMediaRevealed=true;
			V.setVisibilityAnimated(sensitiveOverlay, View.GONE);
			layout.setVisibility(View.VISIBLE);
			bindCaptionTrack();
		}

		private void hideSensitive(){
			if(!item.sensitiveRevealed)
				return;
			updateBlurhashInSensitiveOverlay();
			item.sensitiveRevealed=false;
			captions.setVisibility(View.GONE);
			V.setVisibilityAnimated(sensitiveOverlay, View.VISIBLE, ()->layout.setVisibility(View.INVISIBLE));
		}

		// MAMMUT: G14 — "The Caption Track": one full-width caption band per described attachment,
		// clamped to two lines with an in-place expand affordance. Rebuilt wholesale on every bind
		// so a recycled row can never keep a caption from a previous post.
		private void bindCaptionTrack(){
			captions.removeAllViews();
			if((item.forceInlineAlt || GlobalUserPreferences.showInlineAltText) && item.sensitiveRevealed){
				final Status boundStatus=item.status;
				int totalAttachments=item.attachments.size();
				boolean showLabel=shouldShowCaptionIndexLabel(totalAttachments);
				String labelPattern=showLabel ? activity.getString(R.string.sk_caption_attachment_label) : null;
				int renderedBands=0;
				for(int index=0; index<totalAttachments; index++){
					Attachment att=item.attachments.get(index);
					if(TextUtils.isEmpty(att.description))
						continue;
					View band=activity.getLayoutInflater().inflate(R.layout.media_caption_band, captions, false);
					View divider=band.findViewById(R.id.caption_divider);
					TextView label=band.findViewById(R.id.caption_label);
					TextView captionText=band.findViewById(R.id.caption_text);
					TextView toggle=band.findViewById(R.id.caption_toggle);
					if(shouldShowCaptionDivider(renderedBands))
						divider.setVisibility(View.VISIBLE);
					String indexLabel=formatCaptionIndexLabel(labelPattern, index, totalAttachments);
					if(indexLabel!=null){
						label.setText(indexLabel);
						label.setVisibility(View.VISIBLE);
						captionText.setPaddingRelative(
								captionText.getPaddingStart(),
								V.dp(2),
								captionText.getPaddingEnd(),
								captionText.getPaddingBottom()
						);
					}
					String attachmentID=att.id;
					String description=att.description;
					boolean expanded=attachmentID!=null && boundStatus.expandedInlineAltAttachments.contains(attachmentID);
					captionText.setText(description);
					applyCaptionExpansion(captionText, toggle, expanded);
					boolean truncated=isCaptionTruncated(captionText, description, 2);
					// Never truncate silently: the affordance shows whenever more text exists
					toggle.setVisibility(expanded || truncated ? View.VISIBLE : View.GONE);
					captionText.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom)->{
						int newWidth=right-left;
						int oldWidth=oldRight-oldLeft;
						if(newWidth<=0 || newWidth==oldWidth)
							return;
						band.post(()->{
							if(band.getParent()!=captions)
								return;
							int currentWidth=captionText.getWidth();
							if(currentWidth<=0)
								return;
							boolean isExpanded=(attachmentID!=null && boundStatus.expandedInlineAltAttachments.contains(attachmentID))
									|| captionText.getMaxLines()==Integer.MAX_VALUE;
							boolean nowTruncated;
							Layout textLayout=captionText.getLayout();
							if(!isExpanded && textLayout!=null){
								int lineCount=textLayout.getLineCount();
								nowTruncated=lineCount>2 || (lineCount>0 && textLayout.getEllipsisCount(lineCount-1)>0);
							}else{
								nowTruncated=isCaptionTruncatedForViewWidth(captionText, description, 2, currentWidth);
							}
							int targetVisibility=isExpanded || nowTruncated ? View.VISIBLE : View.GONE;
							if(toggle.getVisibility()!=targetVisibility)
								toggle.setVisibility(targetVisibility);
						});
					});
					toggle.setOnClickListener(v->{
						boolean nowExpanded=attachmentID!=null
								? !boundStatus.expandedInlineAltAttachments.contains(attachmentID)
								: captionText.getMaxLines()!=Integer.MAX_VALUE;
						if(attachmentID!=null){
							if(nowExpanded)
								boundStatus.expandedInlineAltAttachments.add(attachmentID);
							else
								boundStatus.expandedInlineAltAttachments.remove(attachmentID);
						}
						applyCaptionExpansion(captionText, toggle, nowExpanded);
						toggle.setVisibility(nowExpanded || isCaptionTruncated(captionText, description, 2) ? View.VISIBLE : View.GONE);
					});
					captions.addView(band);
					renderedBands++;
				}
			}
			captions.setVisibility(captions.getChildCount()>0 ? View.VISIBLE : View.GONE);
		}

		private void applyCaptionExpansion(TextView captionText, TextView toggle, boolean expanded){
			captionText.setMaxLines(expanded ? Integer.MAX_VALUE : 2);
			captionText.setEllipsize(expanded ? null : TextUtils.TruncateAt.END);
			toggle.setText(expanded ? R.string.sk_collapse : R.string.sk_read_full_description);
		}

		// Bind-time measure, same approach as TextStatusDisplayItem's collapseLongPosts check:
		// lay the text out at the caption's real width and compare line counts. Wraps (never
		// clips) under font scaling because the band is wrap_content height in both states.
		private boolean isCaptionTruncated(TextView captionText, String text, int maxLines){
			int captionPadding=captionText.getPaddingStart()+captionText.getPaddingEnd();
			int width;
			if(captionText.getWidth()>0){
				width=computeCaptionTextWidth(captionText.getWidth(), 0, 0, captionPadding);
			}else{
				int displayWidth=activity.getResources().getDisplayMetrics().widthPixels;
				int wrapperPadding=wrapper.getPaddingStart()+wrapper.getPaddingEnd();
				width=computeCaptionTextWidth(recyclerParent.getWidth(), displayWidth, wrapperPadding, captionPadding);
			}
			return isCaptionTruncatedAtContentWidth(captionText, text, maxLines, width);
		}

		private boolean isCaptionTruncatedForViewWidth(TextView captionText, String text, int maxLines, int viewWidth){
			int captionPadding=captionText.getPaddingStart()+captionText.getPaddingEnd();
			int width=computeCaptionTextWidth(viewWidth, 0, 0, captionPadding);
			return isCaptionTruncatedAtContentWidth(captionText, text, maxLines, width);
		}

		private boolean isCaptionTruncatedAtContentWidth(TextView captionText, String text, int maxLines, int width){
			if(width<=0)
				return false;
			StaticLayout layout=StaticLayout.Builder.obtain(text, 0, text.length(), captionText.getPaint(), width)
					.setAlignment(Layout.Alignment.ALIGN_NORMAL)
					.setLineSpacing(captionText.getLineSpacingExtra(), captionText.getLineSpacingMultiplier())
					.setIncludePad(false)
					.build();
			return layout.getLineCount()>maxLines;
		}

		public MediaGridLayout getLayout(){
			return layout;
		}

		public View getSensitiveOverlay(){
			return sensitiveOverlay;
		}
	}
}
