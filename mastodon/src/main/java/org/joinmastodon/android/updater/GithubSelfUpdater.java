package org.joinmastodon.android.updater;

import android.app.Activity;
import android.content.Intent;

import org.joinmastodon.android.BuildConfig;

import androidx.annotation.Nullable;

public abstract class GithubSelfUpdater{
	private static GithubSelfUpdater instance;
	public static boolean forceUpdate;

	public static GithubSelfUpdater getInstance(){
		if(instance==null){
			try{
				Class<?> c=Class.forName("org.joinmastodon.android.updater.GithubSelfUpdaterImpl");
				instance=(GithubSelfUpdater) c.newInstance();
			}catch(IllegalAccessException|InstantiationException|ClassNotFoundException ignored){
			}
		}
		return instance;
	}

	public static boolean needSelfUpdating(){
		return BuildConfig.BUILD_TYPE.equals("githubRelease") || BuildConfig.BUILD_TYPE.equals("githubDebug") /* MOSHIDON */ || BuildConfig.BUILD_TYPE.equals("nightly");
	}

	public abstract void maybeCheckForUpdates();

	public void checkForUpdatesNow(@Nullable CheckCallback callback){
		maybeCheckForUpdates();
	}

	public abstract GithubSelfUpdater.UpdateState getState();

	public abstract GithubSelfUpdater.UpdateInfo getUpdateInfo();

	public abstract void downloadUpdate();

	public abstract void installUpdate(Activity activity);

	public abstract float getDownloadProgress();

	public abstract void cancelDownload();

	public abstract void handleIntentFromInstaller(Intent intent, Activity activity);

	public abstract void reset();

	@Nullable
	public String getLastError(){
		return null;
	}

	public void clearLastError(){}

	@Nullable
	public String getDismissedVersion(){
		return null;
	}

	public void dismissVersion(@Nullable String version){}

	public boolean isPendingInstallAfterPermission(){
		return false;
	}

	public void setPendingInstallAfterPermission(boolean pending){}

	public interface CheckCallback{
		void onCheckFinished(CheckResult result, @Nullable UpdateInfo info, @Nullable String errorMessage);
	}

	public enum CheckResult{
		UPDATE_AVAILABLE,
		UP_TO_DATE,
		ERROR
	}

	public enum UpdateState{
		NO_UPDATE,
		CHECKING,
		UPDATE_AVAILABLE,
		DOWNLOADING,
		DOWNLOADED
	}

	public static class UpdateInfo{
		public String version;
		public long size;
		@Nullable
		public String releaseNotes;
		@Nullable
		public String htmlUrl;
	}
}
