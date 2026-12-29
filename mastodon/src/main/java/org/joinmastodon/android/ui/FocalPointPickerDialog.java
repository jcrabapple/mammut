package org.joinmastodon.android.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.PointF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.joinmastodon.android.R;
import org.joinmastodon.android.ui.views.FocalPointPickerView;

import java.util.function.Consumer;

import me.grishka.appkit.imageloader.ViewImageLoader;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

/**
 * Modal dialog allowing authors to pick an image attachment's Mastodon focal point
 * with a draggable crosshair, live crop guide, and reset-to-center action.
 */
public final class FocalPointPickerDialog{
	private FocalPointPickerDialog(){}

	public static AlertDialog show(
			@NonNull Context context,
			@Nullable Uri localUri,
			@Nullable String remoteUrl,
			@Nullable Drawable placeholder,
			@Nullable PointF initialFocus,
			@NonNull Consumer<PointF> onConfirm
	){
		View content=LayoutInflater.from(context).inflate(R.layout.dialog_focal_point_picker, null);
		FocalPointPickerView picker=content.findViewById(R.id.focal_point_picker);
		picker.setFocalPoint(initialFocus);

		int loadSize=V.dp(480);
		if(localUri!=null){
			ViewImageLoader.load(picker, placeholder, new UrlImageLoaderRequest(localUri, loadSize, loadSize));
		}else if(!TextUtils.isEmpty(remoteUrl)){
			ViewImageLoader.load(picker, placeholder, new UrlImageLoaderRequest(remoteUrl, loadSize, loadSize));
		}else if(placeholder!=null){
			picker.setImageDrawable(placeholder);
		}

		AlertDialog dialog=new M3AlertDialogBuilder(context)
				.setTitle(R.string.focal_point_picker_title)
				.setView(content)
				.setPositiveButton(R.string.save, (d, which)->onConfirm.accept(picker.getFocalPoint()))
				.setNegativeButton(R.string.cancel, null)
				.setNeutralButton(R.string.focal_point_reset, null)
				.show();

		Button resetButton=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
		if(resetButton!=null){
			resetButton.setOnClickListener(v->{
				picker.resetFocalPoint();
				picker.announceReset();
			});
		}

		return dialog;
	}
}
