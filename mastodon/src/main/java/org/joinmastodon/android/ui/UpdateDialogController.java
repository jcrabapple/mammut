package org.joinmastodon.android.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.E;
import org.joinmastodon.android.R;
import org.joinmastodon.android.events.SelfUpdateStateChangedEvent;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.updater.GithubSelfUpdater;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * In-app Material 3 update dialog for Mammut's GitHub self-updater.
 * Shows release notes, live verified-download progress, error recovery, and
 * automatically hands off to the Android package installer when a user-triggered
 * download finishes.
 */
public final class UpdateDialogController{
	@Nullable
	private static UpdateDialogController activeController;

	private final Activity activity;
	private final GithubSelfUpdater updater;
	private final AlertDialog dialog;
	private final View contentView;
	private final TextView sizeView;
	private final TextView notesLabelView;
	private final View notesScrollView;
	private final TextView notesView;
	private final View progressWrap;
	private final ProgressBar progressBar;
	private final TextView progressText;
	private final TextView errorView;

	private boolean autoInstallOnDownload;
	private boolean dismissed;

	private final Runnable progressPoller=new Runnable(){
		@Override
		public void run(){
			if(dismissed || activity.isFinishing() || activity.isDestroyed())
				return;
			if(updater.getState()==GithubSelfUpdater.UpdateState.DOWNLOADING){
				int pct=Math.round(updater.getDownloadProgress()*100f);
				if(pct>=100){
					progressBar.setIndeterminate(true);
					progressText.setText(R.string.update_verifying);
				}else{
					progressBar.setIndeterminate(false);
					progressBar.setProgress(pct);
					progressText.setText(activity.getString(R.string.downloading_update, pct));
				}
				contentView.postDelayed(this, 200);
			}
		}
	};

	public static void show(@NonNull Activity activity){
		if(!GithubSelfUpdater.needSelfUpdating())
			return;
		if(activity.isFinishing() || activity.isDestroyed())
			return;
		GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
		if(updater==null || updater.getUpdateInfo()==null)
			return;
		if(activeController!=null && activeController.isShowingFor(activity))
			return;
		if(activeController!=null)
			activeController.dismissQuietly();
		new UpdateDialogController(activity, updater).present();
	}

	private UpdateDialogController(Activity activity, GithubSelfUpdater updater){
		this.activity=activity;
		this.updater=updater;
		contentView=LayoutInflater.from(activity).inflate(R.layout.dialog_app_update, null);
		sizeView=contentView.findViewById(R.id.update_size);
		notesLabelView=contentView.findViewById(R.id.update_notes_label);
		notesScrollView=contentView.findViewById(R.id.update_notes_scroll);
		notesView=contentView.findViewById(R.id.update_notes);
		progressWrap=contentView.findViewById(R.id.update_progress_wrap);
		progressBar=contentView.findViewById(R.id.update_progress_bar);
		progressText=contentView.findViewById(R.id.update_progress_text);
		errorView=contentView.findViewById(R.id.update_error);

		GithubSelfUpdater.UpdateInfo info=updater.getUpdateInfo();
		String title=info!=null
				? activity.getString(updater.getState()==GithubSelfUpdater.UpdateState.DOWNLOADED
				? R.string.update_ready_header : R.string.update_available_header, info.version)
				: activity.getString(R.string.update_available_title);

		AlertDialog.Builder builder=new M3AlertDialogBuilder(activity)
				.setTitle(title)
				.setView(contentView)
				.setPositiveButton(R.string.update_now, null)
				.setNegativeButton(R.string.update_later, null);
		if(info!=null && !TextUtils.isEmpty(info.htmlUrl)){
			builder.setNeutralButton(R.string.update_view_on_github, null);
		}
		dialog=builder.create();
		dialog.setOnDismissListener(d->onDialogDismissed());
	}

	private void present(){
		activeController=this;
		E.register(this);
		dialog.show();

		Button positive=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
		Button negative=dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
		Button neutral=dialog.getButton(DialogInterface.BUTTON_NEUTRAL);

		if(positive!=null)
			positive.setOnClickListener(v->onPositiveClick());
		if(negative!=null)
			negative.setOnClickListener(v->onNegativeClick());
		if(neutral!=null){
			neutral.setOnClickListener(v->{
				GithubSelfUpdater.UpdateInfo info=updater.getUpdateInfo();
				if(info!=null && !TextUtils.isEmpty(info.htmlUrl))
					UiUtils.launchWebBrowser(activity, info.htmlUrl);
			});
		}

		bindState();
	}

	private boolean isShowingFor(Activity a){
		return !dismissed && activity==a && dialog.isShowing();
	}

	private void dismissQuietly(){
		if(!dismissed && dialog.isShowing())
			dialog.dismiss();
	}

	private void onDialogDismissed(){
		if(dismissed)
			return;
		dismissed=true;
		contentView.removeCallbacks(progressPoller);
		try{
			E.unregister(this);
		}catch(IllegalArgumentException ignored){
		}
		if(activeController==this)
			activeController=null;
	}

	private void onPositiveClick(){
		GithubSelfUpdater.UpdateState state=updater.getState();
		if(state==GithubSelfUpdater.UpdateState.UPDATE_AVAILABLE){
			updater.clearLastError();
			autoInstallOnDownload=true;
			updater.downloadUpdate();
			bindState();
		}else if(state==GithubSelfUpdater.UpdateState.DOWNLOADED){
			dialog.dismiss();
			updater.installUpdate(activity);
		}
	}

	private void onNegativeClick(){
		GithubSelfUpdater.UpdateState state=updater.getState();
		if(state==GithubSelfUpdater.UpdateState.DOWNLOADING){
			autoInstallOnDownload=false;
			updater.cancelDownload();
			bindState();
		}else{
			GithubSelfUpdater.UpdateInfo info=updater.getUpdateInfo();
			if(info!=null)
				updater.dismissVersion(info.version);
			dialog.dismiss();
		}
	}

	@Subscribe
	public void onSelfUpdateStateChanged(SelfUpdateStateChangedEvent ev){
		if(dismissed || activity.isFinishing() || activity.isDestroyed())
			return;
		if(ev.state==GithubSelfUpdater.UpdateState.DOWNLOADED && autoInstallOnDownload){
			autoInstallOnDownload=false;
			dialog.dismiss();
			updater.installUpdate(activity);
			return;
		}
		if(ev.state==GithubSelfUpdater.UpdateState.NO_UPDATE){
			dialog.dismiss();
			return;
		}
		bindState();
	}

	private void bindState(){
		if(dismissed)
			return;
		GithubSelfUpdater.UpdateInfo info=updater.getUpdateInfo();
		GithubSelfUpdater.UpdateState state=updater.getState();
		if(info==null){
			dialog.dismiss();
			return;
		}

		dialog.setTitle(activity.getString(
				state==GithubSelfUpdater.UpdateState.DOWNLOADED ? R.string.update_ready_header : R.string.update_available_header,
				info.version));

		if(info.size>0){
			sizeView.setVisibility(View.VISIBLE);
			sizeView.setText(activity.getString(R.string.update_download_size, UiUtils.formatFileSize(activity, info.size, true)));
		}else{
			sizeView.setVisibility(View.GONE);
		}

		if(!TextUtils.isEmpty(info.releaseNotes)){
			notesLabelView.setVisibility(View.VISIBLE);
			notesScrollView.setVisibility(View.VISIBLE);
			notesView.setText(info.releaseNotes);
		}else{
			notesLabelView.setVisibility(View.GONE);
			notesScrollView.setVisibility(View.GONE);
		}

		String err=updater.getLastError();
		if(!TextUtils.isEmpty(err) && state!=GithubSelfUpdater.UpdateState.DOWNLOADING){
			errorView.setVisibility(View.VISIBLE);
			errorView.setText(err);
		}else{
			errorView.setVisibility(View.GONE);
		}

		Button positive=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
		Button negative=dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
		contentView.removeCallbacks(progressPoller);

		if(state==GithubSelfUpdater.UpdateState.DOWNLOADING){
			progressWrap.setVisibility(View.VISIBLE);
			if(positive!=null){
				positive.setEnabled(false);
				positive.setText(R.string.update_now);
			}
			if(negative!=null)
				negative.setText(R.string.cancel);
			dialog.setCancelable(false);
			progressPoller.run();
		}else if(state==GithubSelfUpdater.UpdateState.DOWNLOADED){
			progressWrap.setVisibility(View.GONE);
			if(positive!=null){
				positive.setEnabled(true);
				positive.setText(R.string.install_update);
			}
			if(negative!=null)
				negative.setText(R.string.update_later);
			dialog.setCancelable(true);
		}else{
			progressWrap.setVisibility(View.GONE);
			if(positive!=null){
				positive.setEnabled(true);
				positive.setText(R.string.update_now);
			}
			if(negative!=null)
				negative.setText(R.string.update_later);
			dialog.setCancelable(true);
		}
	}
}
