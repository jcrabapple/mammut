package org.joinmastodon.android.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.joinmastodon.android.R;

import java.util.function.Consumer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

public final class M3LoadingDialog{
	private M3LoadingDialog(){}

	public static AlertDialog createIndeterminate(@NonNull Context context, @StringRes int message, boolean cancelable){
		return createIndeterminate(context, context.getString(message), cancelable, null, null);
	}

	public static AlertDialog createIndeterminate(
			@NonNull Context context,
			@NonNull CharSequence message,
			boolean cancelable,
			@Nullable DialogInterface.OnCancelListener onCancelListener,
			@Nullable Consumer<M3AlertDialogBuilder> transform){
		M3AlertDialogBuilder builder=new M3AlertDialogBuilder(context);
		View content=LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_progress_indeterminate, null);
		TextView messageView=content.findViewById(R.id.message);
		messageView.setText(message);

		builder.setView(content);
		builder.setCancelable(cancelable);
		if(transform!=null)
			transform.accept(builder);
		if(cancelable && onCancelListener!=null)
			builder.setOnCancelListener(onCancelListener);
		return builder.create();
	}

	public static AlertDialog showIndeterminate(@NonNull Context context, @StringRes int message, boolean cancelable){
		AlertDialog dialog=createIndeterminate(context, message, cancelable);
		dialog.show();
		return dialog;
	}

	public static AlertDialog showIndeterminate(
			@NonNull Context context,
			@StringRes int message,
			boolean cancelable,
			@Nullable DialogInterface.OnCancelListener onCancelListener){
		AlertDialog dialog=createIndeterminate(context, context.getString(message), cancelable, onCancelListener, null);
		dialog.show();
		return dialog;
	}

	public static HorizontalHandle createHorizontal(
			@NonNull Context context,
			@NonNull CharSequence message,
			int max,
			boolean cancelable){
		M3AlertDialogBuilder builder=new M3AlertDialogBuilder(context);
		View content=LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_progress_horizontal, null);
		TextView messageView=content.findViewById(R.id.message);
		messageView.setText(message);

		int safeMax=Math.max(0, max);
		ProgressBar progressBar=content.findViewById(R.id.progress_bar);
		progressBar.setIndeterminate(false);
		progressBar.setMax(safeMax);
		progressBar.setProgress(0);

		builder.setView(content);
		builder.setCancelable(cancelable);
		AlertDialog dialog=builder.create();
		return new HorizontalHandle(dialog, progressBar, safeMax);
	}

	public static HorizontalHandle showHorizontal(
			@NonNull Context context,
			@StringRes int message,
			int max,
			boolean cancelable){
		HorizontalHandle handle=createHorizontal(context, context.getString(message), max, cancelable);
		handle.show();
		return handle;
	}

	static int clampProgress(int progress, int max){
		int safeMax=Math.max(0, max);
		return Math.max(0, Math.min(progress, safeMax));
	}

	public static final class HorizontalHandle{
		private final AlertDialog dialog;
		private final ProgressBar progressBar;
		private final int max;

		HorizontalHandle(AlertDialog dialog, ProgressBar progressBar, int max){
			this.dialog=dialog;
			this.progressBar=progressBar;
			this.max=max;
		}

		public void show(){
			dialog.show();
		}

		public void setProgress(int progress){
			progressBar.setProgress(clampProgress(progress, max));
		}

		public int getMax(){
			return max;
		}

		public void dismiss(){
			dialog.dismiss();
		}

		public AlertDialog getDialog(){
			return dialog;
		}
	}
}
