package org.joinmastodon.android.fragments.settings;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.ToNumberPolicy;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.fragments.settings.SettingsAboutAppFragment.SettingsImportException;
import org.joinmastodon.android.fragments.settings.SettingsAboutAppFragment.SettingsImportValidator;
import org.joinmastodon.android.fragments.settings.SettingsAboutAppFragment.SettingsSchema;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.utils.UiUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import me.grishka.appkit.imageloader.ImageCache;
import me.grishka.appkit.imageloader.disklrucache.DiskLruCache;

/**
 * MAMMUT: App-wide settings export/import (backup) and local cache storage management.
 */
public class SettingsDataFragment extends BaseSettingsFragment<Void>{
	private static final int IMPORT_RESULT=314;
	private static final int EXPORT_RESULT=271;
	private static final String TAG="SettingsDataFragment";

	private ListItem<Void> exportItem, importItem, mediaCacheItem;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_cat_data);

		onDataLoaded(List.of(
				new SectionHeaderListItem(R.string.settings_section_backup),
				exportItem=new ListItem<>(R.string.export_settings_title, R.string.export_settings_summary, R.drawable.ic_fluent_arrow_export_24_filled, this::onExportClick, 0, false),
				importItem=new ListItem<>(R.string.import_settings_title, R.string.import_settings_summary, R.drawable.ic_fluent_arrow_import_24_filled, this::onImportClick, 0, false),

				new SectionHeaderListItem(R.string.settings_section_storage),
				mediaCacheItem=new ListItem<>(R.string.settings_clear_cache, 0, R.drawable.ic_delete_24px, this::onClearMediaCacheClick)
		));

		updateMediaCacheItem();
	}

	@Override
	protected void doLoadData(int offset, int count){}

	private void onExportClick(ListItem<?> item){
		Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
		intent.setType("application/json");
		intent.putExtra(Intent.EXTRA_TITLE, "mammut-exported-settings.json");
		startActivityForResult(intent, EXPORT_RESULT);
	}

	private void onImportClick(ListItem<?> item){
		new M3AlertDialogBuilder(getContext())
				.setTitle(R.string.import_settings_confirm)
				.setIcon(R.drawable.ic_fluent_warning_24_regular)
				.setMessage(R.string.import_settings_confirm_body)
				.setPositiveButton(R.string.ok, (dialogInterface, i)->{
					Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
					intent.addCategory(Intent.CATEGORY_OPENABLE);
					intent.setType("application/json");
					startActivityForResult(intent, IMPORT_RESULT);
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	@Override
	public void onActivityResult(int requestCode, int resultCode, Intent data){
		Context ctx=getContext();
		if(ctx==null)
			return;
		if(requestCode==IMPORT_RESULT && resultCode==Activity.RESULT_OK){
			Uri uri=data!=null ? data.getData() : null;
			if(uri==null)
				return;
			try(InputStream inputStream=ctx.getContentResolver().openInputStream(uri)){
				if(inputStream==null)
					throw new IOException("null input stream");
				String jsonString=SettingsAboutAppFragment.readCapped(inputStream, SettingsSchema.MAX_IMPORT_BYTES);
				Gson gson=new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
				if(jsonString.isEmpty())
					throw new IOException("empty document");

				JsonObject jsonObject=JsonParser.parseString(jsonString).getAsJsonObject();
				if(!(jsonObject.has("versionName") && jsonObject.has("versionCode") && jsonObject.has("GlobalUserPreferences"))){
					Toast.makeText(ctx, ctx.getString(R.string.import_settings_failed), Toast.LENGTH_SHORT).show();
					return;
				}
				if(jsonObject.has("schemaVersion") && jsonObject.get("schemaVersion").getAsInt()>SettingsSchema.VERSION){
					throw new SettingsImportException("unsupported schemaVersion "+jsonObject.get("schemaVersion").getAsInt());
				}
				String versionName=jsonObject.get("versionName").getAsString();
				int versionCode=jsonObject.get("versionCode").getAsInt();
				Log.i(TAG, "onActivityResult: Reading exported settings ("+versionName+" "+versionCode+")");

				Map<String, ?> jsonGlobalPrefs=gson.fromJson(jsonObject.getAsJsonObject("GlobalUserPreferences"), Map.class);
				LinkedHashMap<String, Object> validatedGlobal=SettingsImportValidator.validate(jsonGlobalPrefs, SettingsSchema.GLOBAL);

				LinkedHashMap<AccountSession, LinkedHashMap<String, Object>> validatedAccounts=new LinkedHashMap<>();
				for(AccountSession accountSession : AccountSessionManager.getInstance().getLoggedInAccounts()){
					JsonObject accountBlock=SettingsSchema.findAccountBlock(jsonObject, accountSession.domain, accountSession.self.id);
					if(accountBlock==null)
						continue;
					Map<String, ?> prefs=gson.fromJson(accountBlock, Map.class);
					validatedAccounts.put(accountSession, SettingsImportValidator.validate(prefs, SettingsSchema.ACCOUNT));
				}

				boolean ok=SettingsAboutAppFragment.applyValidated(GlobalUserPreferences.getPrefs().edit(), validatedGlobal);
				for(Map.Entry<AccountSession, LinkedHashMap<String, Object>> accountEntry : validatedAccounts.entrySet()){
					ok&=SettingsAboutAppFragment.applyValidated(accountEntry.getKey().getRawLocalPreferences().edit(), accountEntry.getValue());
				}
				if(!ok){
					Toast.makeText(ctx, ctx.getString(R.string.import_settings_failed), Toast.LENGTH_SHORT).show();
					return;
				}

				PackageManager packageManager=ctx.getPackageManager();
				Intent intent=packageManager.getLaunchIntentForPackage(ctx.getPackageName());
				ComponentName componentName=intent.getComponent();
				Intent mainIntent=Intent.makeRestartActivityTask(componentName);
				mainIntent.setPackage(ctx.getPackageName());
				ctx.startActivity(mainIntent);
				Runtime.getRuntime().exit(0);
			}catch(IOException | SettingsImportException e){
				Log.w(TAG, "Could not import settings", e);
				Toast.makeText(ctx, ctx.getString(R.string.import_settings_failed), Toast.LENGTH_SHORT).show();
			}catch(RuntimeException e){
				Log.w(TAG, "Could not import settings", e);
				Toast.makeText(ctx, ctx.getString(R.string.import_settings_failed), Toast.LENGTH_SHORT).show();
			}
		}

		if(requestCode==EXPORT_RESULT && resultCode==Activity.RESULT_OK){
			if(data==null || data.getData()==null){
				Toast.makeText(ctx, R.string.error_saving_file, Toast.LENGTH_SHORT).show();
				return;
			}
			try{
				JsonObject jsonObject=SettingsSchema.buildExportDocument(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
						GlobalUserPreferences.getPrefs().getAll(), SettingsAboutAppFragment.collectAccountPrefs());

				File file=new File(ctx.getCacheDir(), "mammut-exported-settings.json");
				try(FileWriter writer=new FileWriter(file)){
					writer.write(jsonObject.toString());
					writer.flush();
				}

				OutputStream os=ctx.getContentResolver().openOutputStream(data.getData());
				if(os==null){
					file.delete();
					throw new IOException("null output stream");
				}
				try(InputStream is=new FileInputStream(file); OutputStream out=os){
					byte[] buffer=new byte[1024];
					int length;
					while((length=is.read(buffer))>0){
						out.write(buffer, 0, length);
					}
					out.flush();
				}finally{
					file.delete();
				}
			}catch(IOException e){
				Log.e(TAG, "Could not export settings", e);
				Toast.makeText(ctx, R.string.error_saving_file, Toast.LENGTH_SHORT).show();
			}
		}
	}

	private void onClearMediaCacheClick(ListItem<?> item){
		Activity activity=getActivity();
		if(activity==null)
			return;
		Context appCtx=activity.getApplicationContext();
		MastodonAPIController.runInBackground(()->{
			ImageCache.getInstance(appCtx).clear();
			activity.runOnUiThread(()->{
				Activity current=getActivity();
				if(current==null || current.isFinishing() || current.isDestroyed())
					return;
				Toast.makeText(current, R.string.media_cache_cleared, Toast.LENGTH_SHORT).show();
				updateMediaCacheItem();
			});
		});
	}

	private void updateMediaCacheItem(){
		Activity activity=getActivity();
		if(activity==null)
			return;
		DiskLruCache cache=ImageCache.getInstance(activity).getDiskCache();
		long size=cache==null ? 0 : cache.size();
		mediaCacheItem.subtitle=UiUtils.formatFileSize(activity, size, false);
		mediaCacheItem.isEnabled=size>0;
		rebindItem(mediaCacheItem);
	}
}
