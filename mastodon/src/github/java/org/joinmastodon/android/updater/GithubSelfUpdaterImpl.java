package org.joinmastodon.android.updater;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.MainActivity;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.events.SelfUpdateStateChangedEvent;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.Snackbar;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

@Keep
public class GithubSelfUpdaterImpl extends GithubSelfUpdater{
	public static final String EXTRA_SHOW_UPDATE_DIALOG="show_update_dialog";
	private static final String NOTIFICATION_CHANNEL_ID="app_updates";
	private static final int UPDATE_NOTIFICATION_ID=9041;
	private static final long CHECK_PERIOD=6*3600*1000L;
	private static final int MAX_SHA256_BYTES=4096;
	private static final String TAG="GithubSelfUpdater";
	private static final String LATEST_RELEASE_URL="https://api.github.com/repos/jcrabapple/mammut/releases/latest";

	private final Handler uiHandler=new Handler(Looper.getMainLooper());
	private volatile UpdateState state=UpdateState.NO_UPDATE;
	private volatile UpdateInfo info;
	private volatile Call activeDownloadCall;
	private volatile long downloadedBytes;
	private volatile long totalBytes;
	private volatile String lastError;
	private volatile boolean pendingInstallAfterPermission;

	public GithubSelfUpdaterImpl(){
		// Clean up any legacy world-writable external-cache APK left by older builds.
		File extCache=MastodonApp.context.getExternalCacheDir();
		if(extCache!=null){
			File legacyApk=new File(extCache, "update.apk");
			if(legacyApk.exists()){
				//noinspection ResultOfMethodCallIgnored
				legacyApk.delete();
			}
		}

		SharedPreferences prefs=getPrefs();
		int checkedByBuild=prefs.getInt("checkedByBuild", 0);
		if(prefs.contains("version") && checkedByBuild==BuildConfig.VERSION_CODE){
			String url=prefs.getString("apkURL", null);
			String shaUrl=prefs.getString("sha256URL", null);
			if(SelfUpdateVerifier.isAllowedDownloadUrl(url) && SelfUpdateVerifier.isAllowedDownloadUrl(shaUrl)){
				info=new UpdateInfo();
				info.version=prefs.getString("version", null);
				info.size=prefs.getLong("apkSize", 0);
				info.releaseNotes=prefs.getString("releaseNotes", null);
				String htmlUrl=prefs.getString("htmlUrl", null);
				info.htmlUrl=SelfUpdateVerifier.isAllowedDownloadUrl(htmlUrl) ? htmlUrl : null;
				File apk=getUpdateApkFile();
				String expectedSha=prefs.getString("apkSha256", null);
				if(apk.isFile() && expectedSha!=null && SelfUpdateVerifier.verifyApkFile(MastodonApp.context, apk, expectedSha, true, forceUpdate)){
					state=UpdateState.DOWNLOADED;
				}else{
					if(apk.exists()){
						//noinspection ResultOfMethodCallIgnored
						apk.delete();
					}
					state=UpdateState.UPDATE_AVAILABLE;
				}
			}else{
				clearPrefs();
			}
		}else if(checkedByBuild!=BuildConfig.VERSION_CODE && checkedByBuild>0){
			// We are in a new version, running for the first time after update. Gotta clean things up.
			deleteUpdateFiles();
			clearPrefs();
			cancelUpdateNotification();
		}
	}

	private SharedPreferences getPrefs(){
		return MastodonApp.context.getSharedPreferences("githubUpdater", Context.MODE_PRIVATE);
	}

	private void clearPrefs(){
		getPrefs().edit()
				.remove("apkSize")
				.remove("version")
				.remove("releaseNotes")
				.remove("htmlUrl")
				.remove("apkURL")
				.remove("sha256URL")
				.remove("apkSha256")
				.remove("checkedByBuild")
				.remove("downloadID")
				.remove("dismissedVersion")
				.remove("lastNotifiedVersion")
				.apply();
	}

	private void deleteUpdateFiles(){
		File apk=getUpdateApkFile();
		if(apk.exists()){
			//noinspection ResultOfMethodCallIgnored
			apk.delete();
		}
		File tmp=getTempApkFile();
		if(tmp.exists()){
			//noinspection ResultOfMethodCallIgnored
			tmp.delete();
		}
	}

	@Override
	public void maybeCheckForUpdates(){
		if(!GlobalUserPreferences.autoCheckUpdates && !forceUpdate)
			return;
		if(state!=UpdateState.NO_UPDATE && state!=UpdateState.UPDATE_AVAILABLE)
			return;
		long timeSinceLastCheck=System.currentTimeMillis()-getPrefs().getLong("lastCheck", 0);
		if(timeSinceLastCheck>CHECK_PERIOD || forceUpdate){
			setState(UpdateState.CHECKING);
			MastodonAPIController.runInBackground(()->actuallyCheckForUpdates(null));
		}
	}

	@Override
	public void checkForUpdatesNow(@Nullable CheckCallback callback){
		if(state==UpdateState.DOWNLOADING){
			if(callback!=null)
				uiHandler.post(()->callback.onCheckFinished(CheckResult.UPDATE_AVAILABLE, info, null));
			return;
		}
		if(state==UpdateState.CHECKING){
			return;
		}
		lastError=null;
		setState(UpdateState.CHECKING);
		MastodonAPIController.runInBackground(()->actuallyCheckForUpdates(callback));
	}

	private void actuallyCheckForUpdates(@Nullable CheckCallback callback){
		CheckResult checkResult=CheckResult.ERROR;
		String checkError=MastodonApp.context.getString(R.string.update_check_failed);
		boolean preservedDownloaded=false;
		Request req=new Request.Builder()
				.url(LATEST_RELEASE_URL)
				.header("Accept", "application/vnd.github+json")
				.build();
		Call call=MastodonAPIController.getHttpClient().newCall(req);
		try(Response resp=call.execute()){
			if(!resp.isSuccessful() || resp.body()==null){
				Log.w(TAG, "actuallyCheckForUpdates: HTTP "+resp.code());
				return;
			}
			JsonElement root=JsonParser.parseReader(resp.body().charStream());
			if(!root.isJsonObject()){
				Log.w(TAG, "actuallyCheckForUpdates: unexpected JSON root");
				return;
			}
			JsonObject obj=root.getAsJsonObject();
			if(!obj.has("tag_name") || obj.get("tag_name").isJsonNull())
				return;
			String tag=obj.get("tag_name").getAsString();
			long newVersion=SelfUpdateVerifier.parseSemanticVersion(tag);
			if(newVersion<0){
				Log.w(TAG, "actuallyCheckForUpdates: release tag has wrong format: "+tag);
				return;
			}
			long curVersion=SelfUpdateVerifier.parseSemanticVersion(BuildConfig.VERSION_NAME);
			if(curVersion<0){
				Log.w(TAG, "actuallyCheckForUpdates: current version has wrong format: "+BuildConfig.VERSION_NAME);
				return;
			}
			if(newVersion>curVersion || forceUpdate){
				boolean forced=forceUpdate;
				forceUpdate=false;
				Pattern pattern=Pattern.compile("v?(\\d+)\\.(\\d+)(?:\\.(\\d+))?");
				Matcher matcher=pattern.matcher(tag);
				String version=matcher.find()
						? matcher.group(1)+"."+matcher.group(2)+(matcher.group(3)!=null ? "."+matcher.group(3) : "")
						: tag;
				String rawBody=obj.has("body") && !obj.get("body").isJsonNull() ? obj.get("body").getAsString() : null;
				String releaseNotes=UpdatePromptPolicy.formatReleaseNotes(rawBody);
				String rawHtmlUrl=obj.has("html_url") && !obj.get("html_url").isJsonNull() ? obj.get("html_url").getAsString() : null;
				String htmlUrl=SelfUpdateVerifier.isAllowedDownloadUrl(rawHtmlUrl) ? rawHtmlUrl : null;
				String apkName=null;
				String apkUrl=null;
				long apkSize=0;
				String sha256Url=null;
				if(obj.has("assets") && obj.get("assets").isJsonArray()){
					for(JsonElement el:obj.getAsJsonArray("assets")){
						if(!el.isJsonObject())
							continue;
						JsonObject asset=el.getAsJsonObject();
						String name=asset.has("name") && !asset.get("name").isJsonNull() ? asset.get("name").getAsString() : "";
						String contentType=asset.has("content_type") && !asset.get("content_type").isJsonNull() ? asset.get("content_type").getAsString() : "";
						String assetState=asset.has("state") && !asset.get("state").isJsonNull() ? asset.get("state").getAsString() : "";
						String downloadUrl=asset.has("browser_download_url") && !asset.get("browser_download_url").isJsonNull() ? asset.get("browser_download_url").getAsString() : null;
						if("application/vnd.android.package-archive".equals(contentType) && "uploaded".equals(assetState) && SelfUpdateVerifier.isAllowedDownloadUrl(downloadUrl)){
							apkName=name;
							apkUrl=downloadUrl;
							apkSize=asset.has("size") ? asset.get("size").getAsLong() : 0L;
							break;
						}
					}
					if(apkName!=null){
						String expectedShaAssetName=apkName+".sha256";
						for(JsonElement el:obj.getAsJsonArray("assets")){
							if(!el.isJsonObject())
								continue;
							JsonObject asset=el.getAsJsonObject();
							String name=asset.has("name") && !asset.get("name").isJsonNull() ? asset.get("name").getAsString() : "";
							String assetState=asset.has("state") && !asset.get("state").isJsonNull() ? asset.get("state").getAsString() : "";
							String downloadUrl=asset.has("browser_download_url") && !asset.get("browser_download_url").isJsonNull() ? asset.get("browser_download_url").getAsString() : null;
							if(expectedShaAssetName.equals(name) && "uploaded".equals(assetState) && SelfUpdateVerifier.isAllowedDownloadUrl(downloadUrl)){
								sha256Url=downloadUrl;
								break;
							}
						}
					}
				}
				if(apkUrl!=null && sha256Url!=null){
					if(BuildConfig.DEBUG)
						Log.d(TAG, "actuallyCheckForUpdates: new version: "+version+(forced ? " (forced)" : ""));
					String prevVersion=getPrefs().getString("version", null);
					String prevSha=getPrefs().getString("apkSha256", null);
					File existingApk=getUpdateApkFile();
					boolean sameAlreadyDownloaded=version.equals(prevVersion)
							&& existingApk.isFile()
							&& prevSha!=null
							&& SelfUpdateVerifier.verifyApkFile(MastodonApp.context, existingApk, prevSha, true, forced);
					if(!sameAlreadyDownloaded && existingApk.exists()){
						deleteUpdateFiles();
					}

					UpdateInfo newInfo=new UpdateInfo();
					newInfo.size=apkSize;
					newInfo.version=version;
					newInfo.releaseNotes=releaseNotes;
					newInfo.htmlUrl=htmlUrl;
					this.info=newInfo;

					SharedPreferences.Editor editor=getPrefs().edit()
							.putLong("apkSize", apkSize)
							.putString("version", version)
							.putString("releaseNotes", releaseNotes)
							.putString("htmlUrl", htmlUrl)
							.putString("apkURL", apkUrl)
							.putString("sha256URL", sha256Url)
							.putInt("checkedByBuild", BuildConfig.VERSION_CODE)
							.remove("downloadID");
					if(!sameAlreadyDownloaded){
						editor.remove("apkSha256");
					}
					editor.apply();

					preservedDownloaded=sameAlreadyDownloaded;
					checkResult=CheckResult.UPDATE_AVAILABLE;
					checkError=null;
				}else{
					checkResult=CheckResult.UP_TO_DATE;
					checkError=null;
				}
			}else{
				// Up to date — clear any stale cached update metadata.
				if(this.info!=null){
					this.info=null;
					deleteUpdateFiles();
					clearPrefs();
					cancelUpdateNotification();
				}
				checkResult=CheckResult.UP_TO_DATE;
				checkError=null;
			}
			getPrefs().edit().putLong("lastCheck", System.currentTimeMillis()).apply();
		}catch(Exception x){
			Log.w(TAG, "actuallyCheckForUpdates", x);
		}finally{
			UpdateState finalState;
			if(info==null){
				finalState=UpdateState.NO_UPDATE;
			}else if(preservedDownloaded){
				finalState=UpdateState.DOWNLOADED;
			}else{
				finalState=UpdateState.UPDATE_AVAILABLE;
			}
			setState(finalState);
			if(finalState==UpdateState.UPDATE_AVAILABLE || finalState==UpdateState.DOWNLOADED){
				maybePostUpdateNotification(finalState, info);
			}
			if(callback!=null){
				CheckResult finalResult=checkResult;
				UpdateInfo finalInfo=info;
				String finalError=checkError;
				uiHandler.post(()->callback.onCheckFinished(finalResult, finalInfo, finalError));
			}
		}
	}

	private void maybePostUpdateNotification(UpdateState currentState, @Nullable UpdateInfo updateInfo){
		if(updateInfo==null)
			return;
		SharedPreferences prefs=getPrefs();
		String lastNotified=prefs.getString("lastNotifiedVersion", null);
		String dismissed=prefs.getString("dismissedVersion", null);
		if(!UpdatePromptPolicy.shouldPostNotification(currentState, updateInfo.version, lastNotified, dismissed))
			return;
		Context ctx=MastodonApp.context;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.TIRAMISU
				&& ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
			return;
		}
		NotificationManager nm=ctx.getSystemService(NotificationManager.class);
		if(nm==null)
			return;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O){
			NotificationChannel channel=new NotificationChannel(
					NOTIFICATION_CHANNEL_ID,
					ctx.getString(R.string.update_notification_channel),
					NotificationManager.IMPORTANCE_DEFAULT);
			nm.createNotificationChannel(channel);
		}
		Intent intent=new Intent(ctx, MainActivity.class);
		intent.setAction(Intent.ACTION_MAIN);
		intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
		intent.putExtra(EXTRA_SHOW_UPDATE_DIALOG, true);
		int piFlags=PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT>=Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
		PendingIntent pendingIntent=PendingIntent.getActivity(ctx, UPDATE_NOTIFICATION_ID, intent, piFlags);

		Notification.Builder builder=Build.VERSION.SDK_INT>=Build.VERSION_CODES.O
				? new Notification.Builder(ctx, NOTIFICATION_CHANNEL_ID)
				: new Notification.Builder(ctx);
		builder.setSmallIcon(R.drawable.ic_apk_install_24px)
				.setContentTitle(ctx.getString(R.string.update_notification_title, updateInfo.version))
				.setContentText(ctx.getString(R.string.update_notification_text))
				.setContentIntent(pendingIntent)
				.setAutoCancel(true);
		if(!TextUtils.isEmpty(updateInfo.releaseNotes)){
			builder.setStyle(new Notification.BigTextStyle().bigText(updateInfo.releaseNotes));
		}
		try{
			nm.notify(UPDATE_NOTIFICATION_ID, builder.build());
			prefs.edit().putString("lastNotifiedVersion", updateInfo.version).apply();
		}catch(SecurityException ignored){
		}
	}

	private void cancelUpdateNotification(){
		NotificationManager nm=MastodonApp.context.getSystemService(NotificationManager.class);
		if(nm!=null)
			nm.cancel(UPDATE_NOTIFICATION_ID);
	}

	private void setState(UpdateState state){
		this.state=state;
		E.post(new SelfUpdateStateChangedEvent(state));
	}

	@Override
	public UpdateState getState(){
		return state;
	}

	@Override
	public UpdateInfo getUpdateInfo(){
		return info;
	}

	@Nullable
	@Override
	public String getLastError(){
		return lastError;
	}

	@Override
	public void clearLastError(){
		lastError=null;
	}

	@Nullable
	@Override
	public String getDismissedVersion(){
		return getPrefs().getString("dismissedVersion", null);
	}

	@Override
	public void dismissVersion(@Nullable String version){
		if(!TextUtils.isEmpty(version)){
			getPrefs().edit().putString("dismissedVersion", version).apply();
		}
		cancelUpdateNotification();
	}

	@Override
	public boolean isPendingInstallAfterPermission(){
		return pendingInstallAfterPermission;
	}

	@Override
	public void setPendingInstallAfterPermission(boolean pending){
		pendingInstallAfterPermission=pending;
	}

	/** Private internal cache path — never world-writable external storage. */
	public File getUpdateApkFile(){
		File dir=new File(MastodonApp.context.getCacheDir(), "self_update");
		//noinspection ResultOfMethodCallIgnored
		dir.mkdirs();
		return new File(dir, "update.apk");
	}

	private File getTempApkFile(){
		File dir=new File(MastodonApp.context.getCacheDir(), "self_update");
		//noinspection ResultOfMethodCallIgnored
		dir.mkdirs();
		return new File(dir, "update.apk.tmp");
	}

	private OkHttpClient downloadClient(){
		return MastodonAPIController.getHttpClient().newBuilder()
				.addNetworkInterceptor(chain->{
					String url=chain.request().url().toString();
					if(!SelfUpdateVerifier.isAllowedDownloadUrl(url))
						throw new IOException("Disallowed update download host: "+chain.request().url().host());
					return chain.proceed(chain.request());
				})
				.build();
	}

	@Override
	public void downloadUpdate(){
		if(state==UpdateState.DOWNLOADING)
			return;
		cancelUpdateNotification();
		lastError=null;
		String apkUrl=getPrefs().getString("apkURL", null);
		String shaUrl=getPrefs().getString("sha256URL", null);
		if(!SelfUpdateVerifier.isAllowedDownloadUrl(apkUrl) || !SelfUpdateVerifier.isAllowedDownloadUrl(shaUrl)){
			Log.w(TAG, "downloadUpdate: refusing unverified update URLs");
			lastError=MastodonApp.context.getString(R.string.update_verify_failed);
			setState(UpdateState.NO_UPDATE);
			return;
		}
		downloadedBytes=0;
		totalBytes=info!=null ? info.size : 0;
		setState(UpdateState.DOWNLOADING);
		MastodonAPIController.runInBackground(()->performVerifiedDownload(apkUrl, shaUrl));
	}

	private void performVerifiedDownload(String apkUrl, String shaUrl){
		OkHttpClient client=downloadClient();
		File tmp=getTempApkFile();
		File target=getUpdateApkFile();
		boolean succeeded=false;
		boolean canceled=false;
		String failureMessage=MastodonApp.context.getString(R.string.update_download_failed);
		try{
			String expectedSha=fetchExpectedSha256(client, shaUrl);
			if(expectedSha==null){
				Log.w(TAG, "performVerifiedDownload: invalid or missing SHA-256 checksum asset");
				failureMessage=MastodonApp.context.getString(R.string.update_verify_failed);
				return;
			}

			Call call=client.newCall(new Request.Builder().url(apkUrl).build());
			activeDownloadCall=call;
			try(Response resp=call.execute()){
				if(!resp.isSuccessful() || resp.body()==null){
					Log.w(TAG, "performVerifiedDownload: APK HTTP "+resp.code());
					return;
				}
				ResponseBody body=resp.body();
				long contentLen=body.contentLength();
				if(contentLen>0)
					totalBytes=contentLen;
				try(InputStream in=body.byteStream(); FileOutputStream out=new FileOutputStream(tmp)){
					byte[] buf=new byte[16384];
					int read;
					long done=0;
					while((read=in.read(buf))>0){
						if(call.isCanceled()){
							canceled=true;
							return;
						}
						out.write(buf, 0, read);
						done+=read;
						downloadedBytes=done;
					}
					out.getFD().sync();
				}
			}catch(IOException x){
				if(call.isCanceled()){
					canceled=true;
					return;
				}
				throw x;
			}finally{
				activeDownloadCall=null;
			}

			if(!SelfUpdateVerifier.verifyApkFile(MastodonApp.context, tmp, expectedSha, true, forceUpdate)){
				Log.w(TAG, "performVerifiedDownload: downloaded APK failed integrity/signature verification");
				failureMessage=MastodonApp.context.getString(R.string.update_verify_failed);
				return;
			}
			if(target.exists()){
				//noinspection ResultOfMethodCallIgnored
				target.delete();
			}
			if(!tmp.renameTo(target)){
				Log.w(TAG, "performVerifiedDownload: failed moving verified APK into place");
				return;
			}
			getPrefs().edit().putString("apkSha256", expectedSha).apply();
			succeeded=true;
		}catch(Exception x){
			if(state!=UpdateState.DOWNLOADING){
				canceled=true;
			}else{
				Log.w(TAG, "performVerifiedDownload failed", x);
			}
		}finally{
			activeDownloadCall=null;
			if(!succeeded && tmp.exists()){
				//noinspection ResultOfMethodCallIgnored
				tmp.delete();
			}
			if(succeeded){
				lastError=null;
				setState(UpdateState.DOWNLOADED);
			}else if(!canceled && state==UpdateState.DOWNLOADING){
				lastError=failureMessage;
				setState(UpdateState.UPDATE_AVAILABLE);
			}
		}
	}

	private String fetchExpectedSha256(OkHttpClient client, String shaUrl) throws IOException{
		Call call=client.newCall(new Request.Builder().url(shaUrl).build());
		activeDownloadCall=call;
		try(Response resp=call.execute()){
			if(!resp.isSuccessful() || resp.body()==null)
				return null;
			ByteArrayOutputStream out=new ByteArrayOutputStream();
			byte[] buf=new byte[1024];
			int total=0;
			int read;
			try(InputStream in=resp.body().byteStream()){
				while((read=in.read(buf))>0){
					total+=read;
					if(total>MAX_SHA256_BYTES)
						return null;
					out.write(buf, 0, read);
				}
			}
			return SelfUpdateVerifier.parseSha256File(out.toString(StandardCharsets.UTF_8.name()));
		}finally{
			activeDownloadCall=null;
		}
	}

	@Override
	public void installUpdate(Activity activity){
		if(activity==null || activity.isFinishing() || activity.isDestroyed())
			return;
		if(state!=UpdateState.DOWNLOADED)
			return;
		cancelUpdateNotification();
		File apk=getUpdateApkFile();
		String expectedSha=getPrefs().getString("apkSha256", null);
		if(!SelfUpdateVerifier.verifyApkFile(activity, apk, expectedSha, true, forceUpdate)){
			deleteUpdateFiles();
			lastError=activity.getString(R.string.update_verify_failed);
			setState(UpdateState.UPDATE_AVAILABLE);
			Snackbar.showMessage(activity, R.string.update_verify_failed, Snackbar.DURATION_LONG);
			return;
		}
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O && !activity.getPackageManager().canRequestPackageInstalls()){
			pendingInstallAfterPermission=true;
			new M3AlertDialogBuilder(activity)
					.setTitle(R.string.update_install_permission_title)
					.setMessage(R.string.update_install_permission_message)
					.setPositiveButton(R.string.update_open_settings, (dlg, which)->{
						Intent settingsIntent=new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:"+activity.getPackageName()));
						activity.startActivity(settingsIntent);
					})
					.setNegativeButton(R.string.cancel, (dlg, which)->pendingInstallAfterPermission=false)
					.show();
			return;
		}
		pendingInstallAfterPermission=false;
		Uri uri=new Uri.Builder().scheme("content").authority(activity.getPackageName()+".self_update_provider").path("update.apk").build();
		Intent intent=new Intent(Build.VERSION.SDK_INT>=Build.VERSION_CODES.N ? Intent.ACTION_VIEW : Intent.ACTION_INSTALL_PACKAGE);
		intent.setDataAndType(uri, "application/vnd.android.package-archive");
		intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
		activity.startActivity(intent);
	}

	@Override
	public float getDownloadProgress(){
		if(state!=UpdateState.DOWNLOADING)
			return 0f;
		long total=totalBytes;
		return total>0 ? Math.min(1f, (float) downloadedBytes/total) : 0f;
	}

	@Override
	public void cancelDownload(){
		if(state!=UpdateState.DOWNLOADING)
			return;
		lastError=null;
		Call call=activeDownloadCall;
		if(call!=null)
			call.cancel();
		activeDownloadCall=null;
		setState(UpdateState.UPDATE_AVAILABLE);
	}

	@Override
	public void handleIntentFromInstaller(Intent intent, Activity activity){
		if(intent==null)
			return;
		int status=intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 0);
		if(status!=PackageInstaller.STATUS_SUCCESS && status!=PackageInstaller.STATUS_PENDING_USER_ACTION){
			String msg=intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
			if(msg!=null)
				Snackbar.showMessage(activity, activity.getString(R.string.error)+": "+msg, Snackbar.DURATION_LONG);
		}
	}

	@Override
	public void reset(){
		Call call=activeDownloadCall;
		if(call!=null)
			call.cancel();
		activeDownloadCall=null;
		pendingInstallAfterPermission=false;
		lastError=null;
		getPrefs().edit().clear().apply();
		deleteUpdateFiles();
		cancelUpdateNotification();
		info=null;
		setState(UpdateState.NO_UPDATE);
	}
}
