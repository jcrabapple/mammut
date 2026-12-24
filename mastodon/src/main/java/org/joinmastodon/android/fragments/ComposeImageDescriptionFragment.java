package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.AltTextGeneratorClient;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.MastodonErrorResponse;
import org.joinmastodon.android.model.Attachment;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.photoviewer.PhotoViewer;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.views.FixedAspectRatioImageView;
import org.joinmastodon.android.utils.BundleIntentCompat;

import java.util.Collections;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.imageloader.ViewImageLoader;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

public class ComposeImageDescriptionFragment extends MastodonToolbarFragment{
	private static final String TAG="ComposeImageDescription";

	private String accountID, attachmentID;
	private EditText edit;
	private FixedAspectRatioImageView image;
	private ContextThemeWrapper themeWrapper;
	private PhotoViewer photoViewer;
	private MenuItem generateAltMenuItem;
	private AltTextGeneratorClient.Handle altTextHandle;
	private boolean generatingAltText;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		accountID=getArguments().getString("account");
		attachmentID=getArguments().getString("attachment");
		setHasOptionsMenu(true);
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		themeWrapper=new ContextThemeWrapper(activity, R.style.Theme_Mastodon_Dark);
		setTitle(R.string.add_alt_text);
	}

	@Override
	public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState){
		return super.onCreateView(themeWrapper.getSystemService(LayoutInflater.class), container, savedInstanceState);
	}

	@Override
	public View onCreateContentView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState){
		View view=inflater.inflate(R.layout.fragment_image_description, container, false);

		edit=view.findViewById(R.id.edit);
		image=view.findViewById(R.id.photo);
		int width=getArguments().getInt("width", 0);
		int height=getArguments().getInt("height", 0);
		if(width>0 && height>0){
			image.setAspectRatio(Math.max(1f, (float)width/height));
		}
		image.setOnClickListener(v->openPhotoViewer());
		Uri uri=BundleIntentCompat.getParcelable(getArguments(), "uri", Uri.class);
		Attachment.Type type=Attachment.Type.valueOf(getArguments().getString("attachmentType"));
		if(type==Attachment.Type.IMAGE)
			ViewImageLoader.load(image, null, new UrlImageLoaderRequest(uri, 1000, 1000));
		else
			loadVideoThumbIntoView(image, uri);
		edit.setText(getArguments().getString("existingDescription"));

		return view;
	}

	private void loadVideoThumbIntoView(ImageView target, Uri uri){
		MastodonAPIController.runInBackground(()->{
			Context context=getActivity();
			if(context==null)
				return;
			try{
				MediaMetadataRetriever mmr=new MediaMetadataRetriever();
				mmr.setDataSource(context, uri);
				Bitmap frame=mmr.getFrameAtTime(3_000_000);
				mmr.release();
				int size=Math.max(frame.getWidth(), frame.getHeight());
				int maxSize=V.dp(250);
				if(size>maxSize){
					float factor=maxSize/(float)size;
					frame=Bitmap.createScaledBitmap(frame, Math.round(frame.getWidth()*factor), Math.round(frame.getHeight()*factor), true);
				}
				Bitmap finalFrame=frame;
				target.post(()->target.setImageBitmap(finalFrame));
			}catch(Exception x){
				Log.w(TAG, "loadVideoThumbIntoView: error getting video frame", x);
			}
		});
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		edit.requestFocus();
		view.postDelayed(()->getActivity().getSystemService(InputMethodManager.class).showSoftInput(edit, 0), 100);
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		inflater.inflate(R.menu.compose_image_description, menu);
		generateAltMenuItem=menu.findItem(R.id.generate_alt);
		Attachment.Type type=Attachment.Type.valueOf(getArguments().getString("attachmentType"));
		if(generateAltMenuItem!=null){
			generateAltMenuItem.setVisible(type==Attachment.Type.IMAGE
					&& AltTextGeneratorClient.hasValidEndpoint(GlobalUserPreferences.aiAltTextApiUrl));
			updateGenerateMenuState();
		}
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		if(item.getItemId()==R.id.generate_alt){
			onGenerateAltClick();
			return true;
		}
		if(item.getItemId()==R.id.help){
			new M3AlertDialogBuilder(themeWrapper)
					.setTitle(R.string.what_is_alt_text)
					.setMessage(UiUtils.fixBulletListInString(themeWrapper, R.string.alt_text_help))
					.setPositiveButton(R.string.ok, null)
					.show();
		}
		return true;
	}

	private void onGenerateAltClick(){
		if(generatingAltText || getActivity()==null)
			return;
		if(!AltTextGeneratorClient.isConfigured(
				GlobalUserPreferences.aiAltTextApiUrl,
				GlobalUserPreferences.aiAltTextApiKey,
				GlobalUserPreferences.aiAltTextModel)){
			new M3AlertDialogBuilder(themeWrapper)
					.setTitle(R.string.alt_text_gen_incomplete_title)
					.setMessage(R.string.alt_text_gen_incomplete_body)
					.setPositiveButton(R.string.ok, null)
					.show();
			return;
		}
		if(!TextUtils.isEmpty(edit.getText().toString().trim())){
			new M3AlertDialogBuilder(themeWrapper)
					.setTitle(R.string.alt_text_gen_replace_title)
					.setMessage(R.string.alt_text_gen_replace_body)
					.setPositiveButton(R.string.alt_text_gen_replace_confirm, (d, w)->startGenerateAlt())
					.setNegativeButton(R.string.cancel, null)
					.show();
			return;
		}
		startGenerateAlt();
	}

	private void startGenerateAlt(){
		Activity activity=getActivity();
		if(activity==null || generatingAltText)
			return;
		Uri uri=BundleIntentCompat.getParcelable(getArguments(), "uri", Uri.class);
		String remoteUrl=uri!=null && ("https".equalsIgnoreCase(uri.getScheme())) ? uri.toString() : null;
		Uri localUri=remoteUrl==null ? uri : null;
		generatingAltText=true;
		edit.setEnabled(false);
		updateGenerateMenuState();

		altTextHandle=AltTextGeneratorClient.generateAltText(
				activity.getApplicationContext(),
				GlobalUserPreferences.aiAltTextApiUrl,
				GlobalUserPreferences.aiAltTextApiKey,
				GlobalUserPreferences.aiAltTextModel,
				localUri,
				null,
				remoteUrl,
				null,
				AltTextGeneratorClient.resolveSystemPrompt(
						GlobalUserPreferences.aiAltTextPromptStyle,
						GlobalUserPreferences.aiAltTextCustomPrompt),
				new Callback<>(){
					@Override
					public void onSuccess(String result){
						generatingAltText=false;
						altTextHandle=null;
						if(getActivity()==null)
							return;
						edit.setEnabled(true);
						edit.setText(result);
						edit.setSelection(edit.getText().length());
						updateGenerateMenuState();
					}

					@Override
					public void onError(ErrorResponse error){
						generatingAltText=false;
						altTextHandle=null;
						if(getActivity()==null)
							return;
						edit.setEnabled(true);
						updateGenerateMenuState();
						String msg=error instanceof MastodonErrorResponse mer && !TextUtils.isEmpty(mer.error)
								? mer.error
								: getString(R.string.error);
						new M3AlertDialogBuilder(themeWrapper)
								.setTitle(R.string.alt_text_gen_error_title)
								.setMessage(msg)
								.setPositiveButton(R.string.retry, (d, w)->startGenerateAlt())
								.setNegativeButton(R.string.ok, null)
								.show();
					}
				});
	}

	private void updateGenerateMenuState(){
		if(generateAltMenuItem==null)
			return;
		if(generatingAltText){
			FrameLayout wrap=new FrameLayout(themeWrapper);
			int pad=V.dp(12);
			wrap.setPadding(pad, pad, pad, pad);
			ProgressBar pb=new ProgressBar(themeWrapper, null, android.R.attr.progressBarStyleSmall);
			pb.setIndeterminate(true);
			wrap.addView(pb, new FrameLayout.LayoutParams(V.dp(24), V.dp(24)));
			generateAltMenuItem.setActionView(wrap);
			generateAltMenuItem.setEnabled(false);
		}else{
			generateAltMenuItem.setActionView(null);
			generateAltMenuItem.setEnabled(true);
		}
	}

	@Override
	public void onDestroy(){
		super.onDestroy();
		if(altTextHandle!=null){
			altTextHandle.cancel();
			altTextHandle=null;
		}
	}

	@Override
	public void onStop(){
		super.onStop();
		deliverResult();
	}

	@Override
	protected LayoutInflater getToolbarLayoutInflater(){
		return LayoutInflater.from(themeWrapper);
	}

	private void deliverResult(){
		Bundle r=new Bundle();
		r.putString("text", edit.getText().toString().trim());
		r.putString("attachment", attachmentID);
		setResult(true, r);
	}

	private void openPhotoViewer(){
		Attachment fakeAttachment=new Attachment();
		fakeAttachment.id="local";
		fakeAttachment.type=Attachment.Type.valueOf(getArguments().getString("attachmentType"));
		int width=getArguments().getInt("width", 0);
		int height=getArguments().getInt("height", 0);
		Uri uri=BundleIntentCompat.getParcelable(getArguments(), "uri", Uri.class);
		fakeAttachment.url=uri.toString();
		fakeAttachment.meta=new Attachment.Metadata();
		fakeAttachment.meta.width=width;
		fakeAttachment.meta.height=height;

		photoViewer=new PhotoViewer(getActivity(), null, Collections.singletonList(fakeAttachment), 0, null, accountID, new PhotoViewer.Listener(){
			@Override
			public void setPhotoViewVisibility(int index, boolean visible){
				image.setAlpha(visible ? 1f : 0f);
			}

			@Override
			public boolean startPhotoViewTransition(int index, @NonNull Rect outRect, @NonNull int[] outCornerRadius){
				int[] pos={0, 0};
				image.getLocationOnScreen(pos);
				outRect.set(pos[0], pos[1], pos[0]+image.getWidth(), pos[1]+image.getHeight());
				image.setElevation(1f);
				return true;
			}

			@Override
			public void setTransitioningViewTransform(float translateX, float translateY, float scale){
				image.setTranslationX(translateX);
				image.setTranslationY(translateY);
				image.setScaleX(scale);
				image.setScaleY(scale);
			}

			@Override
			public void endPhotoViewTransition(){
				Drawable d=image.getDrawable();
				image.setImageDrawable(null);
				image.setImageDrawable(d);

				image.setTranslationX(0f);
				image.setTranslationY(0f);
				image.setScaleX(1f);
				image.setScaleY(1f);
				image.setElevation(0f);
			}

			@Nullable
			@Override
			public Drawable getPhotoViewCurrentDrawable(int index){
				return image.getDrawable();
			}

			@Override
			public void photoViewerDismissed(){
				photoViewer=null;
			}

			@Override
			public void onRequestPermissions(String[] permissions){

			}
		});
		photoViewer.removeMenu();
	}
}
