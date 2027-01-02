package org.joinmastodon.android.ui.viewcontrollers;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.api.AltTextGeneratorClient;
import org.joinmastodon.android.api.MastodonErrorResponse;
import org.joinmastodon.android.api.UploadStaging;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.ProgressListener;
import org.joinmastodon.android.api.requests.statuses.CreateStatus;
import org.joinmastodon.android.api.requests.statuses.GetAttachmentByID;
import org.joinmastodon.android.api.requests.statuses.UpdateAttachment;
import org.joinmastodon.android.api.requests.statuses.UploadAttachment;
import org.joinmastodon.android.fragments.ComposeFragment;
import org.joinmastodon.android.fragments.ComposeImageDescriptionFragment;
import org.joinmastodon.android.drafts.DraftAttachment;
import org.joinmastodon.android.drafts.DraftStore;
import org.joinmastodon.android.model.Attachment;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.ui.FocalPointPickerDialog;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.drawables.EmptyDrawable;
import org.joinmastodon.android.ui.utils.FocalPointMath;
import org.joinmastodon.android.ui.utils.ImageDescriptionMetadata;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.views.FocalPointImageView;
import org.joinmastodon.android.ui.views.ReorderableLinearLayout;
import org.joinmastodon.android.utils.BundleIntentCompat;
import org.joinmastodon.android.utils.TransferSpeedTracker;
import org.parceler.Parcel;
import org.parceler.Parcels;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import me.grishka.appkit.Nav;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.imageloader.ViewImageLoader;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.CubicBezierInterpolator;
import me.grishka.appkit.utils.V;

public class ComposeMediaViewController{
	private static final int MAX_ATTACHMENTS=4;
	private static final String TAG="ComposeMediaViewControl";
	
	private final ComposeFragment fragment;
	
	private ReorderableLinearLayout attachmentsView;
	private HorizontalScrollView attachmentsScroller;

	// MAMMUT: The Caption Track (§3/§4) — inline description rows beneath the strip,
	// keyed by the DraftMediaAttachment they edit so removal/reorder never mispairs text.
	private LinearLayout attachmentDescriptions;
	private final LinkedHashMap<DraftMediaAttachment, DescriptionEditor> descriptionEditors=new LinkedHashMap<>();
	private boolean descriptionBlockHiddenByPoll;

	private ArrayList<DraftMediaAttachment> attachments=new ArrayList<>();
	private boolean attachmentsErrorShowing;

	public ComposeMediaViewController(ComposeFragment fragment){
		this.fragment=fragment;
	}

	public void setView(View view, Bundle savedInstanceState){
		attachmentsView=view.findViewById(R.id.attachments);
		attachmentsScroller=view.findViewById(R.id.attachments_scroller);
		attachmentDescriptions=view.findViewById(R.id.attachment_descriptions);
		attachmentsView.setDividerDrawable(new EmptyDrawable(V.dp(8), 0));
		attachmentsView.setDragListener(new AttachmentDragListener());
		attachmentsView.setMoveInBothDimensions(true);

		if(!fragment.getWasDetached() && savedInstanceState!=null && savedInstanceState.containsKey("attachments")){
			ArrayList<Parcelable> serializedAttachments=BundleIntentCompat.getParcelableArrayList(savedInstanceState, "attachments", Parcelable.class);
			for(Parcelable a:serializedAttachments){
				DraftMediaAttachment att=Parcels.unwrap(a);
				// Audit R2 F6: the transient request/polling handles did not survive
				// the parcel — an UPLOADING attachment rejoins the queue, a PROCESSING
				// one becomes retryable ERROR (its server-side id died with the
				// request). Either way publish is not blocked on a dead request.
				att.state=restoredUploadState(att.state);
				attachmentsView.addView(createMediaAttachmentView(att));
				attachments.add(att);
			}
			attachmentsScroller.setVisibility(View.VISIBLE);
			updateMediaAttachmentsLayout();
		}else if(!attachments.isEmpty()){
			attachmentsScroller.setVisibility(View.VISIBLE);
			for(DraftMediaAttachment att:attachments){
				attachmentsView.addView(createMediaAttachmentView(att));
			}
			updateMediaAttachmentsLayout();
		}
		rebuildDescriptionEditors();
		// Audit R2 F4: (re)binding the view is the reattachment hook — restart
		// polling and advance the queue for work whose callbacks were deferred
		// while the retained composer was detached.
		resumePendingUploadWork();
	}

	public void onViewCreated(Bundle savedInstanceState){
		List<Attachment> initialAttachments=null;
		if(fragment.editingStatus!=null)
			initialAttachments=fragment.editingStatus.mediaAttachments;
		else if(fragment.editingScheduledStatus!=null)
			initialAttachments=fragment.editingScheduledStatus.mediaAttachments;
		if(savedInstanceState==null && initialAttachments!=null && !initialAttachments.isEmpty()){
			attachmentsScroller.setVisibility(View.VISIBLE);
			for(Attachment att:initialAttachments){
				DraftMediaAttachment da=new DraftMediaAttachment();
				da.serverAttachment=att;
				da.description=att.description;
				if(att.meta!=null && att.meta.focus!=null)
					da.focus=new PointF(att.meta.focus.x, att.meta.focus.y);
				da.focusSaved=true;
				da.uri=att.previewUrl!=null ? Uri.parse(att.previewUrl) : null;
				da.state=AttachmentUploadState.DONE;
				attachmentsView.addView(createMediaAttachmentView(da));
				attachments.add(da);
			}
			updateMediaAttachmentsLayout();
			rebuildDescriptionEditors();
		}
	}

	public boolean addMediaAttachment(Uri uri, String description){
		if(getMediaAttachmentsCount()==MAX_ATTACHMENTS){
			showMediaAttachmentError(fragment.getResources().getQuantityString(R.plurals.cant_add_more_than_x_attachments, MAX_ATTACHMENTS, MAX_ATTACHMENTS));
			return false;
		}
		if(uri==null)
			return false;
		String type=fragment.getActivity().getContentResolver().getType(uri);
		if(TextUtils.isEmpty(type)){
			String fn=UiUtils.getFileName(uri);
			int dot=fn!=null ? fn.lastIndexOf('.') : -1;
			if(dot>=0 && dot<fn.length()-1){
				type=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(fn.substring(dot+1).toLowerCase(Locale.US));
			}
		}
		if(TextUtils.isEmpty(type)){
			showMediaAttachmentError(fragment.getString(R.string.media_attachment_unsupported_type, UiUtils.getFileName(uri)));
			return false;
		}
		long size=0;
		try(Cursor cursor=MastodonApp.context.getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)){
			if(cursor!=null && cursor.moveToFirst() && !cursor.isNull(0))
				size=cursor.getLong(0);
		}catch(Exception x){
			Log.w("ComposeFragment", x);
		}
		Instance instance=fragment.instance;
		if(instance!=null && instance.configuration!=null && instance.configuration.mediaAttachments!=null){
			if(instance.configuration.mediaAttachments.supportedMimeTypes!=null && !instance.configuration.mediaAttachments.supportedMimeTypes.contains(preflightMimeType(type))){
				showMediaAttachmentError(fragment.getString(R.string.media_attachment_unsupported_type, UiUtils.getFileName(uri)));
				return false;
			}
			if(!type.startsWith("image/")){
				int sizeLimit=instance.configuration.mediaAttachments.videoSizeLimit;
				if(size>0 && size>sizeLimit){
					float mb=sizeLimit/(float) (1024*1024);
					String sMb=String.format(Locale.getDefault(), mb%1f==0f ? "%.0f" : "%.2f", mb);
					showMediaAttachmentError(fragment.getString(R.string.media_attachment_too_big, UiUtils.getFileName(uri), sMb));
					return false;
				}
			}
		}
		DraftMediaAttachment draft=new DraftMediaAttachment();
		draft.uri=uri;
		draft.mimeType=type;
		draft.description=description;
		draft.fileSize=(int) Math.min(size, Integer.MAX_VALUE);

		UiUtils.beginLayoutTransition(attachmentsScroller);
		attachmentsView.addView(createMediaAttachmentView(draft), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
		attachments.add(draft);
		attachmentsScroller.setVisibility(View.VISIBLE);
		updateMediaAttachmentsLayout();
		rebuildDescriptionEditors();
//		draft.setOverlayVisible(true, false);

		// MAMMUT: The Caption Track (§2) — prefill an empty image description from the
		// file's own metadata. The read is async; if the author has typed by the time it
		// finishes, the prefill is dropped silently.
		if(TextUtils.isEmpty(draft.description) && isImage(draft)){
			prefillDescriptionFromMetadata(draft);
		}

		if(!areThereAnyUploadingAttachments()){
			uploadNextQueuedAttachment();
		}
		fragment.updatePublishButtonState();
		fragment.updateMediaPollStates();
		return true;
	}

	private void updateMediaAttachmentsLayout(){
		int newWidth=attachments.size()>2 ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
		if(newWidth!=attachmentsView.getLayoutParams().width){
			attachmentsView.getLayoutParams().width=newWidth;
			attachmentsScroller.requestLayout();
		}
		for(DraftMediaAttachment att:attachments){
			LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams) att.view.getLayoutParams();
			if(attachments.size()<3){
				lp.width=0;
				lp.weight=1f;
			}else{
				lp.width=V.dp(200);
				lp.weight=0f;
			}
		}
	}

	private void showMediaAttachmentError(String text){
		if(!attachmentsErrorShowing){
			Toast.makeText(fragment.getActivity(), text, Toast.LENGTH_SHORT).show();
			attachmentsErrorShowing=true;
			attachmentsView.postDelayed(()->attachmentsErrorShowing=false, 2000);
		}
	}

	private View createMediaAttachmentView(DraftMediaAttachment draft){
		View thumb=fragment.getActivity().getLayoutInflater().inflate(R.layout.compose_media_thumb, attachmentsView, false);
		FocalPointImageView img=thumb.findViewById(R.id.thumb);
		img.setFocalPoint(draft.focus);
		if(draft.serverAttachment!=null){
			if(draft.serverAttachment.previewUrl!=null)
				ViewImageLoader.load(img, draft.serverAttachment.blurhashPlaceholder, new UrlImageLoaderRequest(draft.serverAttachment.previewUrl, V.dp(250), V.dp(250)));
		}else if(draft.mimeType!=null){
			if(draft.mimeType.startsWith("image/")){
				ViewImageLoader.load(img, null, new UrlImageLoaderRequest(draft.uri, V.dp(250), V.dp(250)));
			}else if(draft.mimeType.startsWith("video/")){
				loadVideoThumbIntoView(img, draft.uri);
			}
		}

		draft.view=thumb;
		draft.imageView=img;
		draft.progressBar=thumb.findViewById(R.id.progress);
		draft.titleView=thumb.findViewById(R.id.title);
		draft.subtitleView=thumb.findViewById(R.id.subtitle);
		draft.removeButton=thumb.findViewById(R.id.delete);
		draft.editButton=thumb.findViewById(R.id.edit);
		draft.focalPointButton=thumb.findViewById(R.id.focal_point);
		draft.dragLayer=thumb.findViewById(R.id.drag_layer);

		draft.removeButton.setTag(draft);
		draft.removeButton.setOnClickListener(this::onRemoveMediaAttachmentClick);
		draft.editButton.setTag(draft);
		draft.focalPointButton.setTag(draft);
		draft.focalPointButton.setOnClickListener(this::onEditFocalPointClick);

		thumb.setOutlineProvider(OutlineProviders.roundedRect(12));
		thumb.setClipToOutline(true);
		img.setOutlineProvider(OutlineProviders.roundedRect(12));
		img.setClipToOutline(true);

		thumb.setBackgroundColor(UiUtils.getThemeColor(fragment.getActivity(), R.attr.colorM3Surface));
		thumb.setOnLongClickListener(v->{
			if(!v.hasTransientState() && attachments.size()>1){
				attachmentsView.startDragging(v);
				return true;
			}
			return false;
		});
		thumb.setTag(draft);


		if(draft.fileSize>0){
			int subtitleRes=switch(Objects.requireNonNullElse(draft.mimeType, "").split("/")[0]){
				case "image" -> R.string.attachment_description_image;
				case "video" -> R.string.attachment_description_video;
				case "audio" -> R.string.attachment_description_audio;
				default -> R.string.attachment_description_unknown;
			};
			draft.subtitleView.setText(fragment.getString(subtitleRes, UiUtils.formatFileSize(fragment.getActivity(), draft.fileSize, true)));
		}else if(draft.serverAttachment!=null){
			int subtitleRes=switch(draft.serverAttachment.type){
				case IMAGE -> R.string.attachment_type_image;
				case VIDEO -> R.string.attachment_type_video;
				case GIFV -> R.string.attachment_type_gif;
				case AUDIO -> R.string.attachment_type_audio;
				case UNKNOWN -> R.string.attachment_type_unknown;
			};
			draft.subtitleView.setText(subtitleRes);
		}
		draft.titleView.setText(fragment.getString(R.string.attachment_x_percent_uploaded, 0));
		draft.removeButton.setImageResource(R.drawable.ic_baseline_close_24);

		if(draft.state==AttachmentUploadState.ERROR){
			draft.titleView.setText(R.string.upload_failed);
			draft.editButton.setImageResource(R.drawable.ic_restart_alt_24px);
			draft.editButton.setOnClickListener(this::onRetryOrCancelMediaUploadClick);
			draft.focalPointButton.setVisibility(View.GONE);
			draft.progressBar.setVisibility(View.GONE);
			draft.setUseErrorColors(true);
		}else if(draft.state==AttachmentUploadState.DONE){
			draft.setDescriptionToTitle();
			draft.progressBar.setVisibility(View.GONE);
			if(isImage(draft)){
				// MAMMUT: The Caption Track (§3) — images have one editor: the inline field.
				// The edit button is hidden; the ALT chip focuses the field. Video/audio
				// keep the edit button and the description dialog.
				draft.editButton.setVisibility(View.GONE);
				draft.focalPointButton.setVisibility(View.VISIBLE);
			}else{
				draft.editButton.setOnClickListener(this::onEditMediaDescriptionClick);
				draft.focalPointButton.setVisibility(View.GONE);
			}
		}else{
			draft.editButton.setVisibility(View.GONE);
			draft.focalPointButton.setVisibility(View.GONE);
			draft.removeButton.setImageResource(R.drawable.ic_baseline_close_24);
			if(draft.state==AttachmentUploadState.PROCESSING){
				draft.titleView.setText(R.string.upload_processing);
			}else{
				draft.titleView.setText(fragment.getString(R.string.attachment_x_percent_uploaded, 0));
			}
		}

		if(isImage(draft)){
			// MAMMUT: The Caption Track (§3, §5) — the ALT status chip focuses the inline field
			draft.titleView.setOnClickListener(v->focusDescriptionEditor(draft));
		}

		return thumb;
	}

	public void addFakeMediaAttachment(Uri uri, String description){
		DraftMediaAttachment draft=new DraftMediaAttachment();
		draft.uri=uri;
		draft.description=description;
		draft.mimeType="image/jpeg";
		draft.fileSize=2473276;
		draft.state=AttachmentUploadState.PROCESSING;
		attachmentsView.addView(createMediaAttachmentView(draft));
		attachments.add(draft);
		attachmentsScroller.setVisibility(View.VISIBLE);
		updateMediaAttachmentsLayout();
		rebuildDescriptionEditors();
		finishMediaAttachmentUpload(draft);
	}

	private void uploadMediaAttachment(DraftMediaAttachment attachment){
		if(areThereAnyUploadingAttachments()){
			throw new IllegalStateException("there is already an attachment being uploaded");
		}
		// Audit R2 F4: the queue walker only calls this while the fragment is
		// attached; guard anyway so a stale callback can never reach the
		// getActivity() NPE the audit found at the old :360.
		if(!isFragmentAttached())
			return;
		attachment.state=AttachmentUploadState.UPLOADING;
		attachment.progressBar.setVisibility(View.VISIBLE);
		// Audit R2 F5: prefer the MIME stored when the attachment was added over a
		// fresh resolver query — a file:// draft URI returns null from getType(),
		// which used to zero maxSize and send the oversized original.
		String resolverType=fragment.getActivity().getContentResolver().getType(attachment.uri);
		String contentType=effectiveUploadMimeType(attachment.mimeType, resolverType);
		int maxSize=maxImagePixelsForUpload(contentType, configuredImageMatrixLimit());
		attachment.progressBar.setProgress(0);
		attachment.speedTracker.reset();
		attachment.speedTracker.addSample(0);
		stageAndUpload(attachment, maxSize, contentType);
	}

	private int configuredImageMatrixLimit(){
		Instance instance=fragment.instance;
		if(instance!=null && instance.configuration!=null && instance.configuration.mediaAttachments!=null)
			return instance.configuration.mediaAttachments.imageMatrixLimit;
		return 0;
	}

	private void onRemoveMediaAttachmentClick(View v){
		DraftMediaAttachment att=(DraftMediaAttachment) v.getTag();
		att.cancelAltTextGeneration();
		if(att.isUploadingOrProcessing())
			att.cancelUpload();
		attachments.remove(att);
		releaseStagedUpload(att);
		if(!areThereAnyUploadingAttachments())
			uploadNextQueuedAttachment();
		if(!attachments.isEmpty())
			UiUtils.beginLayoutTransition(attachmentsScroller);
		attachmentsView.removeView(att.view);
		rebuildDescriptionEditors();
		if(getMediaAttachmentsCount()==0){
			attachmentsScroller.setVisibility(View.GONE);
		}else{
			updateMediaAttachmentsLayout();
		}
		fragment.updatePublishButtonState();
		fragment.updateMediaPollStates();
	}

	private void onRetryOrCancelMediaUploadClick(View v){
		DraftMediaAttachment att=(DraftMediaAttachment) v.getTag();
		if(att.state==AttachmentUploadState.ERROR){
//			att.retryButton.setImageResource(R.drawable.ic_fluent_dismiss_24_filled);
//			att.retryButton.setContentDescription(fragment.getString(R.string.cancel));
			V.setVisibilityAnimated(att.progressBar, View.VISIBLE);
			V.setVisibilityAnimated(att.editButton, View.GONE);
			if(att.focalPointButton!=null)
				att.focalPointButton.setVisibility(View.GONE);
			att.titleView.setText(fragment.getString(R.string.attachment_x_percent_uploaded, 0));
			att.state=AttachmentUploadState.QUEUED;
			att.setUseErrorColors(false);
			if(!areThereAnyUploadingAttachments()){
				uploadNextQueuedAttachment();
			}
		}else{
			onRemoveMediaAttachmentClick(v);
		}
	}

	private static final int MAX_PROCESSING_POLLS=120;
	private static final int MAX_POLL_ERRORS=5;

	private void loadVideoThumbIntoView(ImageView target, Uri uri){
		MastodonAPIController.runBlockingIO(()->{
			Context context=fragment.getActivity();
			if(context==null)
				return;
			MediaMetadataRetriever mmr=new MediaMetadataRetriever();
			try{
				mmr.setDataSource(context, uri);
				Bitmap frame=mmr.getFrameAtTime(3_000_000);
				if(frame==null)
					return;
				int size=Math.max(frame.getWidth(), frame.getHeight());
				int maxSize=V.dp(250);
				if(size>maxSize){
					float factor=maxSize/(float)size;
					Bitmap scaled=Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(frame.getWidth()*factor)), Math.max(1, Math.round(frame.getHeight()*factor)), true);
					if(scaled!=frame)
						frame.recycle();
					frame=scaled;
				}
				Bitmap finalFrame=frame;
				target.post(()->target.setImageBitmap(finalFrame));
			}catch(Exception x){
				Log.w(TAG, "loadVideoThumbIntoView: error getting video frame", x);
			}finally{
				try{
					mmr.release();
				}catch(Exception ignored){}
			}
		});
	}

	private void pollForMediaAttachmentProcessing(DraftMediaAttachment attachment){
		if(destroyed || attachment.serverAttachment==null)
			return;
		attachment.processingPollingRequest=(GetAttachmentByID) new GetAttachmentByID(attachment.serverAttachment.id)
			.setCallback(new Callback<>(){
				@Override
				public void onSuccess(Attachment result){
					attachment.processingPollingRequest=null;
					// Audit R2 F4: removed while the poll was in flight — the tile,
					// its staged file and its request are already gone.
					if(destroyed || !attachments.contains(attachment))
						return;
					attachment.processingPollErrors=0;
					if(!TextUtils.isEmpty(result.url)){
						attachment.processingPollingRunnable=null;
						attachment.serverAttachment=result;
						finishMediaAttachmentUpload(attachment);
					}else if(++attachment.processingPollCount>=MAX_PROCESSING_POLLS){
						attachment.processingPollingRunnable=null;
						failProcessingPoll(attachment, new MastodonErrorResponse("Media processing timed out", 0, null));
					}else if(isFragmentAttached()){
						UiUtils.runOnUiThread(attachment.processingPollingRunnable, 1000);
					}
					// Detached and still processing: the runnable stays armed and
					// resumePendingUploadWork() re-posts it from the reattachment hook.
				}

				@Override
				public void onError(ErrorResponse error){
					attachment.processingPollingRequest=null;
					if(destroyed || !attachments.contains(attachment))
						return;
					if(++attachment.processingPollErrors>=MAX_POLL_ERRORS){
						attachment.processingPollingRunnable=null;
						failProcessingPoll(attachment, error);
						return;
					}
					if(isFragmentAttached())
						UiUtils.runOnUiThread(attachment.processingPollingRunnable, 1000);
				}
			})
			.exec(fragment.getAccountID());
	}

	private void failProcessingPoll(DraftMediaAttachment attachment, ErrorResponse error){
		attachment.state=AttachmentUploadState.ERROR;
		if(!isFragmentAttached())
			return;
		if(attachment.titleView!=null)
			attachment.titleView.setText(R.string.upload_failed);
		if(attachment.editButton!=null){
			V.setVisibilityAnimated(attachment.editButton, View.VISIBLE);
			attachment.editButton.setImageResource(R.drawable.ic_restart_alt_24px);
			attachment.editButton.setOnClickListener(ComposeMediaViewController.this::onRetryOrCancelMediaUploadClick);
		}
		if(attachment.focalPointButton!=null)
			attachment.focalPointButton.setVisibility(View.GONE);
		if(attachment.view!=null)
			attachment.setUseErrorColors(true);
		if(attachment.progressBar!=null)
			V.setVisibilityAnimated(attachment.progressBar, View.GONE);
		fragment.updatePublishButtonState();
		if(!areThereAnyUploadingAttachments())
			uploadNextQueuedAttachment();
	}

	private void finishMediaAttachmentUpload(DraftMediaAttachment attachment){
		if(attachment.state!=AttachmentUploadState.PROCESSING && attachment.state!=AttachmentUploadState.UPLOADING)
			throw new IllegalStateException("Unexpected state "+attachment.state);
		attachment.uploadRequest=null;
		attachment.state=AttachmentUploadState.DONE;
		// t_8ab12a49 S1: the media lives on the server now — keeping the staged copy
		// would leave a full-size duplicate in cache until Android purges it.
		releaseStagedUpload(attachment);
		// Audit R2 F4: while the retained composer is detached there are no live
		// views to update; setView's re-inflation renders the finished tile from
		// state when the fragment reattaches.
		if(!isFragmentAttached())
			return;
		attachment.editButton.setImageResource(R.drawable.ic_edit_24px);
		attachment.removeButton.setImageResource(R.drawable.ic_delete_24px);
		if(isImage(attachment)){
			// MAMMUT: The Caption Track (§3) — one editor for images: the inline field
			attachment.editButton.setVisibility(View.GONE);
			if(attachment.focalPointButton!=null)
				V.setVisibilityAnimated(attachment.focalPointButton, View.VISIBLE);
		}else{
			attachment.editButton.setOnClickListener(this::onEditMediaDescriptionClick);
			V.setVisibilityAnimated(attachment.editButton, View.VISIBLE);
			if(attachment.focalPointButton!=null)
				attachment.focalPointButton.setVisibility(View.GONE);
		}
		V.setVisibilityAnimated(attachment.progressBar, View.GONE);
		attachment.setDescriptionToTitle();
		if(!areThereAnyUploadingAttachments())
			uploadNextQueuedAttachment();
		fragment.updatePublishButtonState();
	}

	private void uploadNextQueuedAttachment(){
		// Audit R2 F4: no queue advancement while the retained composer is
		// detached — resumePendingUploadWork() drives it from the reattachment hook.
		if(!isFragmentAttached())
			return;
		for(DraftMediaAttachment att:attachments){
			if(att.state==AttachmentUploadState.QUEUED){
				uploadMediaAttachment(att);
				return;
			}
		}
	}

	public boolean areThereAnyUploadingAttachments(){
		for(DraftMediaAttachment att:attachments){
			if(att.state==AttachmentUploadState.UPLOADING)
				return true;
		}
		return false;
	}

	private void onEditFocalPointClick(View v){
		Context ctx=fragment.getActivity();
		if(ctx==null)
			return;
		DraftMediaAttachment att=(DraftMediaAttachment) v.getTag();
		if(att==null || !isImage(att))
			return;
		Uri localUri=null;
		if(att.uri!=null){
			String scheme=att.uri.getScheme();
			if(!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)){
				localUri=att.uri;
			}
		}
		String remoteUrl=null;
		if(att.serverAttachment!=null){
			remoteUrl=!TextUtils.isEmpty(att.serverAttachment.url)
					? att.serverAttachment.url
					: att.serverAttachment.previewUrl;
		}
		Drawable rawDrawable=att.imageView!=null ? att.imageView.getDrawable() : null;
		Drawable placeholder=null;
		if(rawDrawable!=null){
			Drawable.ConstantState state=rawDrawable.getConstantState();
			if(state!=null)
				placeholder=state.newDrawable(ctx.getResources()).mutate();
		}
		FocalPointPickerDialog.show(ctx, localUri, remoteUrl, placeholder, att.focus, newFocus->{
			if(destroyed || !attachments.contains(att))
				return;
			boolean wasUnset=att.focus==null;
			boolean unchanged=(wasUnset && FocalPointMath.isDefaultFocus(newFocus.x, newFocus.y))
					|| (!wasUnset && Math.abs(att.focus.x-newFocus.x)<0.001f && Math.abs(att.focus.y-newFocus.y)<0.001f);
			if(!unchanged){
				att.focus=new PointF(newFocus.x, newFocus.y);
				att.focusSaved=false;
				fragment.updatePublishButtonState();
			}
			if(att.imageView!=null){
				att.imageView.setFocalPoint(att.focus);
			}
		});
	}

	private void onEditMediaDescriptionClick(View v){
		DraftMediaAttachment att=(DraftMediaAttachment) v.getTag();
		// MAMMUT: The Caption Track (§3) — the ALT dialog is removed for images in the
		// composer; the inline field is the one editor. Video/audio keep this path.
		if(isImage(att)){
			focusDescriptionEditor(att);
			return;
		}
		if(att.serverAttachment==null)
			return;
		Bundle args=new Bundle();
		args.putString("account", fragment.getAccountID());
		args.putString("attachment", att.serverAttachment.id);
		args.putParcelable("uri", att.uri);
		args.putString("existingDescription", att.description);
		args.putString("attachmentType", att.serverAttachment.type.toString());
		Drawable img=att.imageView.getDrawable();
		if(img!=null){
			args.putInt("width", img.getIntrinsicWidth());
			args.putInt("height", img.getIntrinsicHeight());
		}
		Nav.goForResult(fragment.getActivity(), ComposeImageDescriptionFragment.class, args, ComposeFragment.IMAGE_DESCRIPTION_RESULT, fragment);
	}

	// MAMMUT: The Caption Track (§2-§4) — metadata prefill and the inline description block.

	private static boolean isImage(DraftMediaAttachment att){
		if(att.mimeType!=null)
			return att.mimeType.startsWith("image/");
		return att.serverAttachment!=null && att.serverAttachment.type==Attachment.Type.IMAGE;
	}

	/**
	 * Reads the image's own metadata off the main thread and, if the field is still
	 * empty when the read finishes, fills it as a draft. The callback is keyed by the
	 * DraftMediaAttachment object itself, never by position, so several images added in
	 * quick succession each receive only their own text.
	 */
	private void prefillDescriptionFromMetadata(DraftMediaAttachment draft){
		Uri uri=draft.uri;
		// Local, not-yet-uploaded attachments only — never read remote or uploaded files
		if(uri==null || draft.serverAttachment!=null || !"content".equalsIgnoreCase(uri.getScheme()))
			return;
		MastodonAPIController.runBlockingIO(()->{
			String raw;
			try{
				raw=ImageDescriptionMetadata.read(fragment.getActivity(), uri);
			}catch(Exception x){
				Log.w(TAG, "prefillDescriptionFromMetadata: metadata read failed", x);
				raw=null;
			}
			if(raw==null)
				return;
			// Existing composer sanitizer (Gboard paste guard), then collapse newlines,
			// trim, and truncate to 1500 on a word boundary.
			String prefill=ImageDescriptionMetadata.normalizePrefill(fragment.sanitizeMediaDescription(raw));
			if(TextUtils.isEmpty(prefill))
				return;
			String result=prefill;
			UiUtils.runOnUiThread(()->{
				// Drop silently if the attachment was removed, the author typed while the
				// read was in flight, or a description already exists — never overwrite.
				if(fragment.getActivity()==null || !attachments.contains(draft) || !TextUtils.isEmpty(draft.description))
					return;
				draft.description=result;
				draft.descriptionSaved=false; // make saveAltTextsBeforePublishing send exactly this
				DescriptionEditor editor=descriptionEditors.get(draft);
				if(editor!=null)
					editor.setText(result);
				draft.setDescriptionToTitle(); // filled ALT chip
			});
		});
	}

	/**
	 * Rebuilds the description block beneath the media strip: one row per image, in
	 * attachment order. Rows are keyed by the attachment object in descriptionEditors,
	 * so removing or reordering attachments never mispairs text with an image.
	 */
	private void rebuildDescriptionEditors(){
		if(attachmentDescriptions==null)
			return;
		attachmentDescriptions.removeAllViews();
		descriptionEditors.clear();
		List<DraftMediaAttachment> images=attachments.stream().filter(ComposeMediaViewController::isImage).collect(Collectors.toList());
		int count=images.size();
		for(int i=0;i<count;i++){
			DraftMediaAttachment att=images.get(i);
			DescriptionEditor editor=createDescriptionEditor(att);
			editor.bind(i+1, count);
			descriptionEditors.put(att, editor);
			attachmentDescriptions.addView(editor.view);
		}
		updateDescriptionBlockVisibility();
	}

	private DescriptionEditor createDescriptionEditor(DraftMediaAttachment att){
		View row=fragment.getActivity().getLayoutInflater().inflate(R.layout.compose_attachment_description_row, attachmentDescriptions, false);
		DescriptionEditor editor=new DescriptionEditor(att, row);
		editor.thumb.setOutlineProvider(OutlineProviders.roundedRect(8));
		editor.thumb.setClipToOutline(true);
		if(att.serverAttachment!=null && att.serverAttachment.previewUrl!=null){
			ViewImageLoader.load(editor.thumb, att.serverAttachment.blurhashPlaceholder, new UrlImageLoaderRequest(att.serverAttachment.previewUrl, V.dp(32), V.dp(32)));
		}else if(att.uri!=null){
			ViewImageLoader.load(editor.thumb, null, new UrlImageLoaderRequest(att.uri, V.dp(32), V.dp(32)));
		}
		// Hard 1500 cap; InputFilter truncates paste beyond the limit instead of rejecting it
		editor.field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ImageDescriptionMetadata.MAX_DESCRIPTION_LENGTH)});
		editor.field.addTextChangedListener(new TextWatcher(){
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after){}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count){}

			@Override
			public void afterTextChanged(Editable s){
				if(editor.updating)
					return;
				// Write through to the attachment model on every change: rotation and
				// process death preserve the text, and saveAltTextsBeforePublishing
				// sends exactly what the field shows.
				att.description=s.toString();
				att.descriptionSaved=false;
				att.altTextError=null;
				editor.updateHelperAndCounter();
				att.setDescriptionToTitle(); // ALT chip state follows the field immediately
			}
		});
		editor.generateAltBtn.setOnClickListener(v->onGenerateAltTextClick(att));
		return editor;
	}

	private void onGenerateAltTextClick(DraftMediaAttachment att){
		Context ctx=fragment.getActivity();
		if(ctx==null || att.generatingAltText)
			return;
		if(!AltTextGeneratorClient.isConfigured(
				GlobalUserPreferences.aiAltTextApiUrl,
				GlobalUserPreferences.aiAltTextApiKey,
				GlobalUserPreferences.aiAltTextModel)){
			new M3AlertDialogBuilder(ctx)
					.setTitle(R.string.alt_text_gen_incomplete_title)
					.setMessage(R.string.alt_text_gen_incomplete_body)
					.setPositiveButton(R.string.ok, null)
					.show();
			return;
		}
		if(!TextUtils.isEmpty(att.description)){
			new M3AlertDialogBuilder(ctx)
					.setTitle(R.string.alt_text_gen_replace_title)
					.setMessage(R.string.alt_text_gen_replace_body)
					.setPositiveButton(R.string.alt_text_gen_replace_confirm, (d, w)->startAltTextGeneration(att))
					.setNegativeButton(R.string.cancel, null)
					.show();
			return;
		}
		startAltTextGeneration(att);
	}

	private void startAltTextGeneration(DraftMediaAttachment att){
		Context ctx=fragment.getActivity();
		if(ctx==null || destroyed || !attachments.contains(att) || att.generatingAltText)
			return;
		att.cancelAltTextGeneration();
		att.generatingAltText=true;
		att.altTextError=null;
		DescriptionEditor currentEditor=descriptionEditors.get(att);
		if(currentEditor!=null)
			currentEditor.updateGenerationUi();

		File localFile=resolveLocalImageFile(att);
		String remoteUrl=att.serverAttachment!=null
				? (!TextUtils.isEmpty(att.serverAttachment.url) ? att.serverAttachment.url : att.serverAttachment.previewUrl)
				: null;

		att.altTextHandle=AltTextGeneratorClient.generateAltText(
				ctx.getApplicationContext(),
				GlobalUserPreferences.aiAltTextApiUrl,
				GlobalUserPreferences.aiAltTextApiKey,
				GlobalUserPreferences.aiAltTextModel,
				att.uri,
				localFile,
				remoteUrl,
				fragment.getSelectedLanguageTag(),
				AltTextGeneratorClient.resolveSystemPrompt(
						GlobalUserPreferences.aiAltTextPromptStyle,
						GlobalUserPreferences.aiAltTextCustomPrompt),
				new Callback<>(){
					@Override
					public void onSuccess(String generated){
						att.generatingAltText=false;
						att.altTextHandle=null;
						att.altTextError=null;
						if(destroyed || fragment.getActivity()==null || !attachments.contains(att))
							return;
						att.description=generated;
						att.descriptionSaved=false;
						DescriptionEditor ed=descriptionEditors.get(att);
						if(ed!=null){
							ed.setText(generated);
							ed.updateGenerationUi();
						}
						att.setDescriptionToTitle();
					}

					@Override
					public void onError(ErrorResponse error){
						att.generatingAltText=false;
						att.altTextHandle=null;
						Context activity=fragment.getActivity();
						if(destroyed || activity==null || !attachments.contains(att))
							return;
						String msg=error instanceof MastodonErrorResponse mer && !TextUtils.isEmpty(mer.error)
								? mer.error
								: activity.getString(R.string.error);
						att.altTextError=msg;
						DescriptionEditor ed=descriptionEditors.get(att);
						if(ed!=null)
							ed.updateGenerationUi();
						new M3AlertDialogBuilder(activity)
								.setTitle(R.string.alt_text_gen_error_title)
								.setMessage(msg)
								.setPositiveButton(R.string.retry, (d, w)->startAltTextGeneration(att))
								.setNegativeButton(R.string.ok, null)
								.show();
					}
				});
	}

	@Nullable
	private static File resolveLocalImageFile(DraftMediaAttachment att){
		UploadStaging.StagedUpload staged=att.stagedUpload;
		if(staged!=null && staged.file!=null && staged.file.isFile())
			return staged.file;
		if(!TextUtils.isEmpty(att.draftFilePath)){
			File f=new File(att.draftFilePath);
			if(f.isFile())
				return f;
		}
		return null;
	}

	public void setDescriptionBlockHiddenByPoll(boolean hidden){
		descriptionBlockHiddenByPoll=hidden;
		updateDescriptionBlockVisibility();
	}

	private void updateDescriptionBlockVisibility(){
		if(attachmentDescriptions==null)
			return;
		boolean show=!descriptionEditors.isEmpty() && !descriptionBlockHiddenByPoll;
		attachmentDescriptions.setVisibility(show ? View.VISIBLE : View.GONE);
	}

	/**
	 * Scrolls the image's row into view and focuses its field, showing the keyboard.
	 * Used by the ALT status chip (and, defensively, the hidden edit button path).
	 */
	private void focusDescriptionEditor(DraftMediaAttachment att){
		DescriptionEditor editor=descriptionEditors.get(att);
		if(editor==null || fragment.getActivity()==null)
			return;
		updateDescriptionBlockVisibility();
		editor.view.post(()->{
			editor.view.requestRectangleOnScreen(new Rect(0, 0, editor.view.getWidth(), editor.view.getHeight()), false);
			editor.field.requestFocus();
			InputMethodManager imm=(InputMethodManager)fragment.getActivity().getSystemService(Context.INPUT_METHOD_SERVICE);
			if(imm!=null)
				imm.showSoftInput(editor.field, InputMethodManager.SHOW_IMPLICIT);
		});
	}

	/**
	 * One row of the description block: 32dp thumbnail, "Image N" label, multiline field,
	 * and a shared helper/counter slot (§3, §5).
	 */
	private class DescriptionEditor{
		final DraftMediaAttachment attachment;
		final View view;
		final ImageView thumb;
		final TextView label, helper;
		final EditText field;
		final View generateAltContainer;
		final ImageButton generateAltBtn;
		final ProgressBar generateAltProgress;
		boolean updating;

		DescriptionEditor(DraftMediaAttachment attachment, View view){
			this.attachment=attachment;
			this.view=view;
			thumb=view.findViewById(R.id.thumb);
			label=view.findViewById(R.id.label);
			field=view.findViewById(R.id.edit);
			helper=view.findViewById(R.id.helper);
			generateAltContainer=view.findViewById(R.id.generate_alt_container);
			generateAltBtn=view.findViewById(R.id.generate_alt_btn);
			generateAltProgress=view.findViewById(R.id.generate_alt_progress);
		}

		void bind(int imageIndex, int imageCount){
			label.setText(fragment.getString(R.string.image_x, imageIndex));
			field.setContentDescription(fragment.getString(R.string.image_description_a11y, imageIndex, imageCount));
			setText(attachment.description);
			updateGenerationUi();
		}

		void setText(String text){
			if(Objects.equals(text==null ? "" : text, field.getText().toString())){
				updateHelperAndCounter();
				return;
			}
			updating=true;
			field.setText(text);
			updating=false;
			updateHelperAndCounter();
		}

		void updateGenerationUi(){
			boolean showAction=AltTextGeneratorClient.hasValidEndpoint(GlobalUserPreferences.aiAltTextApiUrl)
					|| attachment.generatingAltText;
			generateAltContainer.setVisibility(showAction ? View.VISIBLE : View.GONE);
			generateAltBtn.setVisibility(attachment.generatingAltText ? View.INVISIBLE : View.VISIBLE);
			generateAltBtn.setEnabled(!attachment.generatingAltText);
			generateAltProgress.setVisibility(attachment.generatingAltText ? View.VISIBLE : View.GONE);
			field.setEnabled(!attachment.generatingAltText);
			updateHelperAndCounter();
		}

		/**
		 * Helper line when the field is empty; "N/1500" counter only in the last 200
		 * characters (§3); live generation status or error when active; hidden otherwise.
		 * The slot is a polite live region so announcements stay non-intrusive (§5).
		 */
		void updateHelperAndCounter(){
			Context ctx=helper.getContext();
			if(attachment.generatingAltText){
				helper.setVisibility(View.VISIBLE);
				helper.setTextColor(UiUtils.getThemeColor(ctx, R.attr.colorM3Primary));
				helper.setText(R.string.alt_text_gen_generating);
				return;
			}
			if(!TextUtils.isEmpty(attachment.altTextError)){
				helper.setVisibility(View.VISIBLE);
				helper.setTextColor(UiUtils.getThemeColor(ctx, R.attr.colorM3Error));
				helper.setText(attachment.altTextError);
				return;
			}
			helper.setTextColor(UiUtils.getThemeColor(ctx, R.attr.colorM3OnSurfaceVariant));
			int len=field.getText().length();
			if(len>ImageDescriptionMetadata.MAX_DESCRIPTION_LENGTH-200){
				helper.setVisibility(View.VISIBLE);
				helper.setText(fragment.getString(R.string.image_description_counter, len, ImageDescriptionMetadata.MAX_DESCRIPTION_LENGTH));
			}else if(len==0){
				helper.setVisibility(View.VISIBLE);
				helper.setText(R.string.image_description_helper);
			}else{
				helper.setVisibility(View.GONE);
			}
		}
	}

	public int getMediaAttachmentsCount(){
		return attachments.size();
	}
	
	private boolean destroyed;

	public void cancelAllUploads(){
		destroyed=true;
		for(DraftMediaAttachment att:attachments){
			att.cancelAltTextGeneration();
			if(att.isUploadingOrProcessing())
				att.cancelUpload();
			// t_8ab12a49 S1: every call site (fragment destroy, thread-segment removal)
			// discards these attachments, so the staged copies die with them.
			releaseStagedUpload(att);
		}
	}
	
	public void setAltTextByID(String attID, String text){
		if(attID==null)
			return;
		for(DraftMediaAttachment att:attachments){
			if(att.serverAttachment!=null && attID.equals(att.serverAttachment.id)){
				att.descriptionSaved=false;
				att.description=text;
				att.setDescriptionToTitle();
				break;
			}
		}
	}
	
	public List<String> getAttachmentIDs(){
		return attachments.stream().filter(a->a.serverAttachment!=null).map(a->a.serverAttachment.id).collect(Collectors.toList());
	}

	public List<CreateStatus.Request.MediaAttribute> getAttachmentAttributes(){
		List<CreateStatus.Request.MediaAttribute> mediaAttributes = new ArrayList<>();
		for (DraftMediaAttachment att:attachments){
			if(att.serverAttachment==null)
				continue;
			mediaAttributes.add(new CreateStatus.Request.MediaAttribute(att.serverAttachment.id, att.description, FocalPointMath.formatFocus(att.focus)));
		}
		return mediaAttributes;
	}
	
	public boolean isEmpty(){
		return attachments.isEmpty();
	}

	public boolean hasUnsavedMediaMetadataChanges(){
		for(DraftMediaAttachment att:attachments){
			if(!att.focusSaved || !att.descriptionSaved)
				return true;
		}
		return false;
	}

	public boolean hasMediaMetadataChangesRelativeTo(@Nullable List<Attachment> originals){
		if(hasUnsavedMediaMetadataChanges())
			return true;
		if(originals==null || originals.size()!=attachments.size())
			return false;
		for(int i=0;i<attachments.size();i++){
			DraftMediaAttachment current=attachments.get(i);
			Attachment orig=originals.get(i);
			String origDesc=orig.description!=null ? orig.description : "";
			String curDesc=current.description!=null ? current.description : "";
			if(!origDesc.equals(curDesc))
				return true;
			String origFocus=orig.meta!=null && orig.meta.focus!=null
					? FocalPointMath.formatFocus(new PointF(orig.meta.focus.x, orig.meta.focus.y)) : null;
			String curFocus=FocalPointMath.formatFocus(current.focus);
			if(!Objects.equals(origFocus, curFocus))
				return true;
		}
		return false;
	}

	public boolean canAddMoreAttachments(){
		return attachments.size()<MAX_ATTACHMENTS;
	}

	public int getMissingAltTextAttachmentCount(){
		int count=0;
		for(DraftMediaAttachment att:attachments){
			if(TextUtils.isEmpty(att.description))
				count++;
		}
		return count;
	}

	public boolean areAllAttachmentsImages(){
		for(DraftMediaAttachment att:attachments){
			if(!isImageAttachment(att.mimeType, att.serverAttachment!=null ? att.serverAttachment.type : null))
				return false;
		}
		return true;
	}

	/** Pure image-type predicate (fixes inverted == Attachment.Type.IMAGE bug). */
	static boolean isImageAttachment(String mimeType, Attachment.Type serverType){
		if(mimeType!=null)
			return mimeType.toLowerCase(Locale.ROOT).startsWith("image/");
		return serverType==Attachment.Type.IMAGE;
	}

	public int getMaxAttachments(){
		return MAX_ATTACHMENTS;
	}

	/**
	 * Wave 3 Q-H11: immutable UI-thread snapshot of one attachment's draft-save inputs,
	 * eliminating cross-thread reads of mutable {@link DraftMediaAttachment} fields.
	 */
	public static final class DraftAttachmentSnapshot{
		final DraftMediaAttachment owner;
		final Uri uri;
		final String mimeType;
		final String description;
		final String draftFilePath;
		final String focus;

		DraftAttachmentSnapshot(DraftMediaAttachment owner){
			this.owner=owner;
			this.uri=owner.uri;
			this.mimeType=owner.mimeType;
			this.description=owner.description;
			this.draftFilePath=owner.draftFilePath;
			this.focus=FocalPointMath.formatFocus(owner.focus);
		}
	}

	public List<DraftAttachmentSnapshot> snapshotAttachments(){
		List<DraftAttachmentSnapshot> out=new ArrayList<>(attachments.size());
		for(DraftMediaAttachment att:attachments)
			out.add(new DraftAttachmentSnapshot(att));
		return out;
	}

	public List<DraftAttachment> buildDraftAttachments(List<DraftAttachmentSnapshot> snapshot, DraftStore store, String draftId) throws IOException{
		List<DraftAttachment> result=new ArrayList<>();
		for(DraftAttachmentSnapshot snap:snapshot){
			if(snap.mimeType==null)
				throw new IOException("attachment has no mime type to persist");
			DraftAttachment da=new DraftAttachment();
			da.mimeType=snap.mimeType;
			da.description=snap.description;
			da.focus=snap.focus;
			String existing=snap.draftFilePath;
			if(existing!=null && new File(existing).exists()){
				da.filePath=existing;
			}else if(snap.uri!=null){
				String importedPath=store.importMedia(draftId, snap.uri, snap.mimeType);
				da.filePath=importedPath;
				// Wave 3 Q-H11: record private copy path back on the owner attachment so
				// subsequent autosaves reuse it even after temporary picker grants expire.
				UiUtils.runOnUiThread(()->snap.owner.draftFilePath=importedPath);
			}else{
				throw new IOException("attachment has no source to copy from");
			}
			result.add(da);
		}
		return result;
	}

	/**
	 * Re-adds an attachment from a resumed draft, queued for upload. The stored
	 * description is the author's text, not a suggestion — this method never
	 * runs the Caption Track metadata prefill. The file stays a {@code file://}
	 * URI: the upload pipeline reads it through the app's own resolver, so no
	 * FileProvider (and no cross-account exposure of the drafts directory) is
	 * needed — the request bodies stat {@code file://} URIs directly, and
	 * ContentResolver.openInputStream serves them like any content URI.
	 */
	public void addRestoredAttachment(DraftAttachment da){
		if(da.filePath==null)
			return;
		File f=new File(da.filePath);
		if(!f.exists())
			return;
		Uri uri=Uri.fromFile(f);
		DraftMediaAttachment draft=new DraftMediaAttachment();
		draft.uri=uri;
		draft.draftFilePath=da.filePath;
		draft.mimeType=da.mimeType;
		draft.description=da.description;
		draft.focus=FocalPointMath.parseDraftFocusPoint(da.focus);
		draft.focusSaved=(draft.focus==null);
		draft.fileSize=(int)Math.min(f.length(), Integer.MAX_VALUE);
		draft.state=AttachmentUploadState.QUEUED;
		attachmentsView.addView(createMediaAttachmentView(draft), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
		attachments.add(draft);
		attachmentsScroller.setVisibility(View.VISIBLE);
		updateMediaAttachmentsLayout();
		rebuildDescriptionEditors();
		if(!areThereAnyUploadingAttachments())
			uploadNextQueuedAttachment();
		fragment.updatePublishButtonState();
		fragment.updateMediaPollStates();
	}

	public int getNonDoneAttachmentCount(){
		int nonDoneAttachmentCount=0;
		for(DraftMediaAttachment att:attachments){
			if(att.state!=AttachmentUploadState.DONE)
				nonDoneAttachmentCount++;
		}
		return nonDoneAttachmentCount;
	}

	// MAMMUT: Composer 2.0 (§4) — thread support. Each thread segment owns one
	// ComposeMediaViewController; these three methods let ComposeFragment
	// move attachment lists between segments (reorder), drop a published
	// prefix without touching the server, and rebind views after either.

	/**
	 * Drops every attachment from this segment: in-flight uploads are
	 * cancelled, the strip is emptied and hidden. Used when the segment the
	 * attachments belonged to was already published — the copies stay on the
	 * server, attached to the published post.
	 */
	public void clearAllAttachments(){
		for(DraftMediaAttachment att:new ArrayList<>(attachments)){
			att.cancelAltTextGeneration();
			if(att.isUploadingOrProcessing())
				att.cancelUpload();
			releaseStagedUpload(att);
		}
		attachments.clear();
		if(attachmentsView!=null)
			attachmentsView.removeAllViews();
		if(attachmentsScroller!=null)
			attachmentsScroller.setVisibility(View.GONE);
		rebuildDescriptionEditors();
		fragment.updatePublishButtonState();
		fragment.updateMediaPollStates();
	}

	/**
	 * Rebuilds the strip from the retained attachment list, re-inflating one
	 * tile per attachment. Used when a card is re-created after its view was
	 * destroyed (rotation) or when two segments swapped their lists.
	 */
	public void reloadViewsFromState(){
		if(attachmentsView==null)
			return;
		attachmentsView.removeAllViews();
		for(DraftMediaAttachment att:attachments){
			attachmentsView.addView(createMediaAttachmentView(att), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
		}
		attachmentsScroller.setVisibility(attachments.isEmpty() ? View.GONE : View.VISIBLE);
		updateMediaAttachmentsLayout();
		rebuildDescriptionEditors();
		// Audit R2 F4: rebind-after-swap is also a reattachment point — deferred
		// polling and queued uploads resume here.
		resumePendingUploadWork();
		fragment.updatePublishButtonState();
		fragment.updateMediaPollStates();
	}

	/**
	 * Swaps the attachment lists of two segments. Private state is
	 * accessible across instances of this class, so the exchange never
	 * copies DraftMediaAttachment objects — the same objects keep their
	 * upload state and descriptions, only their segment changes.
	 */
	public void swapAttachmentsWith(ComposeMediaViewController other){
		ArrayList<DraftMediaAttachment> tmp=other.attachments;
		other.attachments=this.attachments;
		this.attachments=tmp;
		reloadViewsFromState();
		other.reloadViewsFromState();
	}

	public void saveAltTextsBeforePublishing(Runnable onSuccess, Consumer<ErrorResponse> onError){
		ArrayList<UpdateAttachment> updateAltTextRequests=new ArrayList<>();
		for(DraftMediaAttachment att:attachments){
			if((!att.descriptionSaved || !att.focusSaved) && att.serverAttachment!=null && (fragment.editingStatus==null || !fragment.editingStatus.mediaAttachments.contains(att.serverAttachment))){
				UpdateAttachment req=new UpdateAttachment(att.serverAttachment.id, att.description, FocalPointMath.formatFocus(att.focus));
				req.setCallback(new Callback<>(){
							@Override
							public void onSuccess(Attachment result){
								att.descriptionSaved=true;
								att.focusSaved=true;
								att.serverAttachment=result;
								updateAltTextRequests.remove(req);
								if(updateAltTextRequests.isEmpty())
									onSuccess.run();
							}

							@Override
							public void onError(ErrorResponse error){
								onError.accept(error);
							}
						})
						.exec(fragment.getAccountID());
				updateAltTextRequests.add(req);
			}
		}
		if(updateAltTextRequests.isEmpty())
			onSuccess.run();
	}

	public void onSaveInstanceState(Bundle outState){
		if(!attachments.isEmpty()){
			ArrayList<Parcelable> serializedAttachments=new ArrayList<>(attachments.size());
			for(DraftMediaAttachment att:attachments){
				serializedAttachments.add(Parcels.wrap(att));
			}
			outState.putParcelableArrayList("attachments", serializedAttachments);
		}
	}

	@Parcel
	public static class DraftMediaAttachment{
		public Attachment serverAttachment;
		public Uri uri;
		public transient UploadAttachment uploadRequest;
		public transient GetAttachmentByID processingPollingRequest;
		public String description;
		public String mimeType;
		public AttachmentUploadState state=AttachmentUploadState.QUEUED;
		public int fileSize;
		public boolean descriptionSaved=true;
		public PointF focus;
		public boolean focusSaved=true;
		/** MAMMUT: Composer 2.0 — path of this file's private copy in the draft directory, once saved (non-transient so it survives process death). */
		public String draftFilePath;
		public transient int processingPollCount;
		public transient int processingPollErrors;
		/** t_54414ac0: the verified local copy + transcode, kept so a retry reuses it instead of
		 *  re-opening a picker URI whose read grant may already have expired. Written on the
		 *  staging thread and read on the UI thread; the runOnUiThread post gives a
		 *  happens-before edge to every UI-thread reader, and volatile keeps the intent
		 *  explicit. */
		public transient volatile UploadStaging.StagedUpload stagedUpload;

		public transient View view;
		public transient ProgressBar progressBar;
		public transient ImageButton removeButton, editButton, focalPointButton;
		public transient Runnable processingPollingRunnable;
		public transient FocalPointImageView imageView;
		public transient TextView titleView, subtitleView;
		public transient TransferSpeedTracker speedTracker=new TransferSpeedTracker();
		private transient boolean errorColors;
		private transient Animator errorTransitionAnimator;
		public transient View dragLayer;
		public transient AltTextGeneratorClient.Handle altTextHandle;
		public transient boolean generatingAltText;
		public transient String altTextError;

		public void cancelAltTextGeneration(){
			generatingAltText=false;
			if(altTextHandle!=null){
				altTextHandle.cancel();
				altTextHandle=null;
			}
		}

		public void cancelUpload(){
			switch(state){
				case UPLOADING -> {
					if(uploadRequest!=null){
						uploadRequest.cancel();
						uploadRequest=null;
					}
				}
				case PROCESSING -> {
					if(processingPollingRunnable!=null){
						UiUtils.removeCallbacks(processingPollingRunnable);
						processingPollingRunnable=null;
					}
					if(processingPollingRequest!=null){
						processingPollingRequest.cancel();
						processingPollingRequest=null;
					}
				}
				default -> throw new IllegalStateException("Unexpected state "+state);
			}
		}

		public boolean isUploadingOrProcessing(){
			return state==AttachmentUploadState.UPLOADING || state==AttachmentUploadState.PROCESSING;
		}

		public void setDescriptionToTitle(){
			// MAMMUT: The Caption Track (§3) — for images the tile's label is a status chip:
			// filled when a description exists, outlined when not, and tapping it focuses
			// the matching inline field. Video/audio keep the old label behavior.
			if(ComposeMediaViewController.isImage(this)){
				updateAltChip();
				return;
			}
			if(TextUtils.isEmpty(description)){
				titleView.setText(R.string.add_alt_text);
				titleView.setTextColor(UiUtils.getThemeColor(titleView.getContext(), R.attr.colorM3Error));
			}else{
				titleView.setText(description);
				titleView.setTextColor(UiUtils.getThemeColor(titleView.getContext(), R.attr.colorM3OnSurface));
			}
		}

		/**
		 * MAMMUT: The Caption Track (§3, §5) — the ALT chip. Only applies once the upload
		 * is done; while uploading, the title keeps showing progress.
		 */
		private void updateAltChip(){
			if(titleView==null || state!=AttachmentUploadState.DONE)
				return;
			boolean described=!TextUtils.isEmpty(description);
			Context ctx=titleView.getContext();
			GradientDrawable bg=new GradientDrawable();
			bg.setCornerRadius(V.dp(12));
			if(described){
				bg.setColor(UiUtils.getThemeColor(ctx, R.attr.colorM3Primary));
				titleView.setTextColor(UiUtils.getThemeColor(ctx, R.attr.colorM3OnPrimary));
			}else{
				bg.setColor(0x00000000);
				bg.setStroke(V.dp(1), UiUtils.getThemeColor(ctx, R.attr.colorM3Outline));
				titleView.setTextColor(UiUtils.getThemeColor(ctx, R.attr.colorM3OnSurfaceVariant));
			}
			titleView.setBackground(bg);
			titleView.setText(R.string.alt_chip);
			titleView.setPadding(V.dp(8), 0, V.dp(8), 0);
			ViewGroup.LayoutParams lp=titleView.getLayoutParams();
			if(lp instanceof RelativeLayout.LayoutParams){
				RelativeLayout.LayoutParams rlp=(RelativeLayout.LayoutParams) lp;
				rlp.width=ViewGroup.LayoutParams.WRAP_CONTENT;
				rlp.height=V.dp(24);
				rlp.setMarginStart(V.dp(8));
				rlp.setMarginEnd(0);
				titleView.setLayoutParams(rlp);
			}
		}

		public void setUseErrorColors(boolean use){
			if(errorColors==use)
				return;
			errorColors=use;
			if(errorTransitionAnimator!=null)
				errorTransitionAnimator.cancel();
			AnimatorSet set=new AnimatorSet();
			int color1, color2, color3;
			if(use){
				color1=UiUtils.getThemeColor(view.getContext(), R.attr.colorM3ErrorContainer);
				color2=UiUtils.getThemeColor(view.getContext(), R.attr.colorM3Error);
				color3=UiUtils.getThemeColor(view.getContext(), R.attr.colorM3OnErrorContainer);
			}else{
				color1=UiUtils.getThemeColor(view.getContext(), R.attr.colorM3Surface);
				color2=UiUtils.getThemeColor(view.getContext(), R.attr.colorM3OnSurface);
				color3=UiUtils.getThemeColor(view.getContext(), R.attr.colorM3OnSurfaceVariant);
			}
			set.playTogether(
					ObjectAnimator.ofArgb(view, "backgroundColor", ((ColorDrawable)view.getBackground()).getColor(), color1),
					ObjectAnimator.ofArgb(titleView, "textColor", titleView.getCurrentTextColor(), color2),
					ObjectAnimator.ofArgb(subtitleView, "textColor", subtitleView.getCurrentTextColor(), color3),
					ObjectAnimator.ofArgb(removeButton.getDrawable(), "tint", subtitleView.getCurrentTextColor(), color3)
			);
			editButton.getDrawable().setTint(color3);
			set.setDuration(250);
			set.setInterpolator(CubicBezierInterpolator.DEFAULT);
			set.addListener(new AnimatorListenerAdapter(){
				@Override
				public void onAnimationEnd(Animator animation){
					errorTransitionAnimator=null;
				}
			});
			set.start();
			errorTransitionAnimator=set;
		}
	}

	enum AttachmentUploadState{
		QUEUED,
		UPLOADING,
		PROCESSING,
		ERROR,
		DONE
	}

	private class AttachmentDragListener implements ReorderableLinearLayout.OnDragListener{
		private final HashMap<View, Animator> currentAnimations=new HashMap<>();

		@Override
		public void onSwapItems(int oldIndex, int newIndex){
			attachments.add(newIndex, attachments.remove(oldIndex));
		}

		@Override
		public void onDragStart(View view){
			if(currentAnimations.containsKey(view))
				currentAnimations.get(view).cancel();
			fragment.mainLayout.setClipChildren(false);
			AnimatorSet set=new AnimatorSet();
			DraftMediaAttachment att=(DraftMediaAttachment) view.getTag();
			att.dragLayer.setVisibility(View.VISIBLE);
			set.playTogether(
					ObjectAnimator.ofFloat(view, View.TRANSLATION_Z, V.dp(3)),
					ObjectAnimator.ofFloat(att.dragLayer, View.ALPHA, 0.16f)
			);
			set.setDuration(150);
			set.setInterpolator(CubicBezierInterpolator.DEFAULT);
			set.addListener(new AnimatorListenerAdapter(){
				@Override
				public void onAnimationEnd(Animator animation){
					currentAnimations.remove(view);
				}
			});
			currentAnimations.put(view, set);
			set.start();
		}

		@Override
		public void onDragEnd(View view){
			if(currentAnimations.containsKey(view))
				currentAnimations.get(view).cancel();
			// MAMMUT: The Caption Track (§4) — rows follow the new attachment order
			rebuildDescriptionEditors();
			AnimatorSet set=new AnimatorSet();
			DraftMediaAttachment att=(DraftMediaAttachment) view.getTag();
			set.playTogether(
					ObjectAnimator.ofFloat(att.dragLayer, View.ALPHA, 0),
					ObjectAnimator.ofFloat(view, View.TRANSLATION_Z, 0),
					ObjectAnimator.ofFloat(view, View.TRANSLATION_X, 0),
					ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 0)
			);
			set.setDuration(200);
			set.setInterpolator(CubicBezierInterpolator.DEFAULT);
			set.addListener(new AnimatorListenerAdapter(){
				@Override
				public void onAnimationEnd(Animator animation){
					if(currentAnimations.isEmpty())
						fragment.mainLayout.setClipChildren(true);
					att.dragLayer.setVisibility(View.GONE);
					currentAnimations.remove(view);
				}
			});
			currentAnimations.put(view, set);
			set.start();
		}
	}

	/**
	 * t_54414ac0: stage the file once (verified local copy, HEIC→JPEG) off the main thread, then
	 * upload from that copy. The provider's size column is never consulted and a retry reuses the
	 * staged file, so an expired picker grant cannot turn into a second, different failure.
	 */
	private void stageAndUpload(DraftMediaAttachment attachment, int maxSize, String mime){
		final String fileName=UiUtils.getFileName(attachment.uri);
		if(attachment.stagedUpload!=null){
			performUpload(attachment, attachment.stagedUpload, maxSize, fileName);
			return;
		}
		MastodonAPIController.runBlockingIO(()->{
			UploadStaging.StagedUpload staged;
			try{
				staged=UploadStaging.stage(MastodonApp.context, attachment.uri, UploadStaging.sourceFor(attachment.uri, mime, fileName), maxSize);
			}catch(Throwable t){
				UiUtils.runOnUiThread(()->{
					// t_8ab12a49 M2 + Wave 3 Q-H9: dropped or controller destroyed while staging.
					if(destroyed || !attachments.contains(attachment))
						return;
					onLocalUploadError(attachment, t);
				});
				return;
			}
			attachment.stagedUpload=staged;
			UiUtils.runOnUiThread(()->{
				if(destroyed || !attachments.contains(attachment)){
					releaseStaged(staged);
					attachment.stagedUpload=null;
					return;
				}
				performUpload(attachment, staged, maxSize, fileName);
			});
		});
	}

	private void performUpload(DraftMediaAttachment attachment, UploadStaging.StagedUpload staged, int maxSize, String fileName){
		final String sentFocus=FocalPointMath.formatFocus(attachment.focus);
		attachment.uploadRequest=(UploadAttachment) new UploadAttachment(staged, maxSize, attachment.description, staged.transcodedFromHeic ? withJpegExtension(fileName) : fileName, sentFocus)
				.setProgressListener(new ProgressListener(){
					@Override
					public void onProgress(long transferred, long total){
						if(fragment.getActivity()==null)
							return;
						float progressFraction=transferred/(float)total;
						int progress=Math.round(progressFraction*attachment.progressBar.getMax());
						if(Build.VERSION.SDK_INT>=24)
							attachment.progressBar.setProgress(progress, true);
						else
							attachment.progressBar.setProgress(progress);

						attachment.titleView.setText(fragment.getString(R.string.attachment_x_percent_uploaded, Math.round(progressFraction*100f)));

						attachment.speedTracker.setTotalBytes(total);
//						attachment.uploadStateTitle.setText(fragment.getString(R.string.file_upload_progress, UiUtils.formatFileSize(fragment.getActivity(), transferred, true), UiUtils.formatFileSize(fragment.getActivity(), total, true)));
						attachment.speedTracker.addSample(transferred);
					}
				})
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Attachment result){
						// Audit R2 F4: decide from presence + attachment state, never
						// from which views happen to be alive — a stale callback on a
						// removed attachment is ignored outright, and a detached
						// fragment gets model state only.
						UploadSuccessDecision decision=planUploadSuccess(attachments.contains(attachment), isFragmentAttached(), !TextUtils.isEmpty(result.url));
						if(decision==UploadSuccessDecision.IGNORE)
							return;
						attachment.serverAttachment=result;
						if(Objects.equals(sentFocus, FocalPointMath.formatFocus(attachment.focus)))
							attachment.focusSaved=true;
						switch(decision){
							case FINISH -> finishMediaAttachmentUpload(attachment);
							case FINISH_DEFERRED -> {
								attachment.uploadRequest=null;
								attachment.state=AttachmentUploadState.DONE;
								releaseStagedUpload(attachment);
							}
							case BEGIN_PROCESSING -> {
								attachment.uploadRequest=null;
								attachment.state=AttachmentUploadState.PROCESSING;
								attachment.processingPollingRunnable=()->pollForMediaAttachmentProcessing(attachment);
								attachment.titleView.setText(R.string.upload_processing);
								UiUtils.runOnUiThread(attachment.processingPollingRunnable, 1000);
								if(!areThereAnyUploadingAttachments())
									uploadNextQueuedAttachment();
							}
							case BEGIN_PROCESSING_DEFERRED -> {
								attachment.uploadRequest=null;
								attachment.state=AttachmentUploadState.PROCESSING;
								attachment.processingPollingRunnable=()->pollForMediaAttachmentProcessing(attachment);
							}
						}
					}

					@Override
					public void onError(ErrorResponse error){
						UploadErrorDecision decision=planUploadError(attachments.contains(attachment), isFragmentAttached());
						attachment.uploadRequest=null;
						if(decision==UploadErrorDecision.IGNORE)
							return;
						attachment.state=AttachmentUploadState.ERROR;
						// Audit R2 F4: detached — reattachment re-inflates the error tile.
						if(decision==UploadErrorDecision.APPLY_DEFERRED)
							return;
						// t_54414ac0 req 4: a 5xx from the media endpoint is the server failing on the bytes it
						// got, not a network error and not a local read failure — say so instead of "upload failed".
						if(error instanceof MastodonErrorResponse mer && mer.httpStatus>=500)
							attachment.titleView.setText(R.string.upload_error_server);
						else
							attachment.titleView.setText(R.string.upload_failed);
//						if(error instanceof MastodonErrorResponse er){
//							if(er.underlyingException instanceof SocketException || er.underlyingException instanceof UnknownHostException || er.underlyingException instanceof InterruptedIOException)
//								attachment.uploadStateText.setText(R.string.upload_error_connection_lost);
//							else
//								attachment.uploadStateText.setText(er.error);
//						}else{
//							attachment.uploadStateText.setText("");
//						}
//						attachment.retryButton.setImageResource(R.drawable.ic_fluent_arrow_clockwise_24_filled);
//						attachment.retryButton.setContentDescription(fragment.getString(R.string.retry_upload));

						V.setVisibilityAnimated(attachment.editButton, View.VISIBLE);
						attachment.editButton.setImageResource(R.drawable.ic_restart_alt_24px);
						attachment.editButton.setOnClickListener(ComposeMediaViewController.this::onRetryOrCancelMediaUploadClick);
						if(attachment.focalPointButton!=null)
							attachment.focalPointButton.setVisibility(View.GONE);
						attachment.setUseErrorColors(true);
						V.setVisibilityAnimated(attachment.progressBar, View.GONE);

						if(!areThereAnyUploadingAttachments())
							uploadNextQueuedAttachment();
					}
				})
				.exec(fragment.getAccountID());
	}

	/** A failure before the request existed: nothing was sent, so say what we could not read. */
	private void onLocalUploadError(DraftMediaAttachment attachment, Throwable t){
		Log.w("ComposeMediaViewController", "Could not stage media for upload", t);
		attachment.uploadRequest=null;
		attachment.state=AttachmentUploadState.ERROR;
		// Audit R2 F4: detached — reattachment re-inflates the error tile.
		if(!isFragmentAttached())
			return;
		attachment.titleView.setText(R.string.upload_error_unreadable);
		V.setVisibilityAnimated(attachment.editButton, View.VISIBLE);
		attachment.editButton.setImageResource(R.drawable.ic_restart_alt_24px);
		attachment.editButton.setOnClickListener(ComposeMediaViewController.this::onRetryOrCancelMediaUploadClick);
		if(attachment.focalPointButton!=null)
			attachment.focalPointButton.setVisibility(View.GONE);
		attachment.setUseErrorColors(true);
		V.setVisibilityAnimated(attachment.progressBar, View.GONE);
		if(!areThereAnyUploadingAttachments())
			uploadNextQueuedAttachment();
	}

	/**
	 * Audit R2 F4/F5/F6/F7 — pure decision seams for the upload lifecycle. The
	 * Android-bound callbacks above delegate to exactly these so the policy is
	 * unit-testable on a plain JVM: what a success/error callback may do, when
	 * the queue may advance, how an in-flight state survives a parcel round-trip,
	 * which MIME decides resize + preflight. Locale.ROOT everywhere: the Turkish
	 * default-locale trap silently misclassified "IMAGE/HEIC".
	 */

	public enum UploadSuccessDecision{
		/** Stale callback — the attachment was removed while the request was in flight. */
		IGNORE,
		/** Attached: run the full finish path (views + queue advance). */
		FINISH,
		/** Detached: model state only; reattachment renders and advances. */
		FINISH_DEFERRED,
		/** Attached: arm processing polling and advance the queue. */
		BEGIN_PROCESSING,
		/** Detached: mark PROCESSING; resumePendingUploadWork() re-arms polling. */
		BEGIN_PROCESSING_DEFERRED
	}

	public enum UploadErrorDecision{
		IGNORE,
		APPLY,
		APPLY_DEFERRED
	}

	public static UploadSuccessDecision planUploadSuccess(boolean stillPresent, boolean attached, boolean hasUrl){
		if(!stillPresent)
			return UploadSuccessDecision.IGNORE;
		if(hasUrl)
			return attached ? UploadSuccessDecision.FINISH : UploadSuccessDecision.FINISH_DEFERRED;
		return attached ? UploadSuccessDecision.BEGIN_PROCESSING : UploadSuccessDecision.BEGIN_PROCESSING_DEFERRED;
	}

	public static UploadErrorDecision planUploadError(boolean stillPresent, boolean attached){
		if(!stillPresent)
			return UploadErrorDecision.IGNORE;
		return attached ? UploadErrorDecision.APPLY : UploadErrorDecision.APPLY_DEFERRED;
	}

	public static final class ResumePlan{
		public final int pollsToRestart;
		public final boolean startNextUpload;

		private ResumePlan(int pollsToRestart, boolean startNextUpload){
			this.pollsToRestart=pollsToRestart;
			this.startNextUpload=startNextUpload;
		}
	}

	/**
	 * F4: what the reattachment hook may restart. Nothing runs while detached;
	 * one upload starts at most (the walker throws on a second concurrent
	 * upload), and polling restarts once per PROCESSING attachment.
	 */
	public static ResumePlan planResume(List<AttachmentUploadState> states, boolean attached){
		if(!attached)
			return new ResumePlan(0, false);
		int polls=0;
		boolean uploading=false, queued=false;
		for(AttachmentUploadState s:states){
			switch(s){
				case UPLOADING -> uploading=true;
				case PROCESSING -> polls++;
				case QUEUED -> queued=true;
			}
		}
		return new ResumePlan(polls, queued && !uploading);
	}

	/** F6: parcel restore maps every in-flight state to something live or retryable. */
	public static AttachmentUploadState restoredUploadState(AttachmentUploadState saved){
		return switch(saved){
			case UPLOADING -> AttachmentUploadState.QUEUED; // the request did not survive — requeue
			case PROCESSING -> AttachmentUploadState.ERROR; // server-side id died with the request — retryable
			default -> saved;
		};
	}

	/** F5: the stored MIME wins; the fresh resolver query is only a fallback. */
	public static String effectiveUploadMimeType(@Nullable String storedMimeType, @Nullable String resolverMimeType){
		return storedMimeType!=null ? storedMimeType : resolverMimeType;
	}

	/** F5: pixels cap for the upload, from the effective MIME and the instance matrix limit. */
	public static int maxImagePixelsForUpload(@Nullable String effectiveMimeType, int configuredMatrixLimit){
		if(effectiveMimeType==null || !effectiveMimeType.startsWith("image/"))
			return 0;
		return configuredMatrixLimit>0 ? configuredMatrixLimit : 2_073_600;
	}

	/** F7: HEIC/HEIF transcode to JPEG before upload, so preflight checks the output MIME. */
	@Nullable
	public static String preflightMimeType(@Nullable String mimeType){
		if(mimeType==null)
			return null;
		String lower=mimeType.toLowerCase(Locale.ROOT);
		if("image/heic".equals(lower) || "image/heif".equals(lower))
			return "image/jpeg";
		return mimeType;
	}

	private boolean isFragmentAttached(){
		return fragment.getActivity()!=null;
	}

	/**
	 * Audit R2 F4 — reattachment/resume hook, called whenever the card view is
	 * (re)bound: setView after rotation or detach, reloadViewsFromState after a
	 * segment swap. While the retained composer was detached, upload callbacks
	 * only updated model state; this restarts deferred processing polling and
	 * advances the queue, exactly once.
	 */
	public void resumePendingUploadWork(){
		if(!isFragmentAttached() || attachmentsView==null)
			return;
		ArrayList<AttachmentUploadState> states=new ArrayList<>(attachments.size());
		for(DraftMediaAttachment att:attachments)
			states.add(att.state);
		ResumePlan plan=planResume(states, true);
		if(plan.pollsToRestart>0){
			for(DraftMediaAttachment att:attachments){
				if(att.state==AttachmentUploadState.PROCESSING && att.processingPollingRunnable!=null && att.processingPollingRequest==null){
					att.titleView.setText(R.string.upload_processing);
					UiUtils.runOnUiThread(att.processingPollingRunnable, 1000);
				}
			}
		}
		if(plan.startNextUpload)
			uploadNextQueuedAttachment();
	}

	private static void releaseStagedUpload(DraftMediaAttachment att){
		releaseStaged(att.stagedUpload);
		att.stagedUpload=null;
	}

	private static void releaseStaged(UploadStaging.StagedUpload staged){
		if(staged!=null && staged.deleteOnRelease && staged.file!=null)
			staged.file.delete();
	}

	private static String withJpegExtension(String name){
		if(name==null || name.isEmpty())
			return "upload.jpg";
		int dot=name.lastIndexOf('.');
		return (dot>0 ? name.substring(0,dot) : name)+".jpg";
	}
}
