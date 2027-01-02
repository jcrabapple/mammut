package org.joinmastodon.android;

import android.app.Fragment;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Toast;

import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.fragments.ComposeFragment;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.utils.BundleIntentCompat;
import org.joinmastodon.android.utils.PackageManagerCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import androidx.annotation.Nullable;
import me.grishka.appkit.FragmentStackActivity;

public class ExternalShareActivity extends FragmentStackActivity{
	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState){
		UiUtils.setUserPreferredTheme(this);
		super.onCreate(savedInstanceState);
		if(savedInstanceState==null){
			List<AccountSession> sessions=AccountSessionManager.getInstance().getLoggedInAccounts();
			if(sessions.isEmpty()){
				Toast.makeText(this, R.string.err_not_logged_in, Toast.LENGTH_SHORT).show();
				finish();
			}else if(sessions.size()==1){
				openComposeFragment(sessions.get(0).getID());
			}else{
				getWindow().setBackgroundDrawable(new ColorDrawable(0xff000000));
				new M3AlertDialogBuilder(this)
						.setItems(sessions.stream().map(as->"@"+as.self.username+"@"+as.domain).toArray(String[]::new), (dialog, which)->{
							openComposeFragment(sessions.get(which).getID());
						})
						.setTitle(R.string.choose_account)
						.setOnCancelListener(dialog -> finish())
						.show();
			}
		}
	}

	private void openComposeFragment(String accountID){
		getWindow().setBackgroundDrawable(null);

		Intent intent=getIntent();
		String text=intent.getStringExtra(Intent.EXTRA_TEXT);
		String subject=intent.getStringExtra(Intent.EXTRA_SUBJECT);
		if(!TextUtils.isEmpty(subject)){
			if(!TextUtils.isEmpty(text)){
				// A shared page arrives as EXTRA_SUBJECT (the title) + EXTRA_TEXT (the link).
				// They are two thoughts, not one line of prose: leave a blank line between them.
				String body=text;
				while(body.startsWith("\n"))
					body=body.substring(1);
				text=subject+"\n\n"+body;
			}else{
				text=subject;
			}
		}
		List<Uri> mediaUris;
		if(Intent.ACTION_SEND.equals(intent.getAction())){
			Uri singleUri=BundleIntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri.class);
			mediaUris=singleUri!=null ? Collections.singletonList(singleUri) : null;
		}else if(Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())){
			// R1 F4/S1.1: EXTRA_STREAM is the primary multi-share channel —
			// many senders populate only it and leave ClipData empty. It
			// wins when both are present; ClipData is the fallback, not a
			// merge.
			mediaUris=ShareBoundary.preferExtraStream(BundleIntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri.class), getClipDataUris(intent));
		}else{
			Toast.makeText(this, "Unexpected intent action: "+intent.getAction(), Toast.LENGTH_SHORT).show();
			finish();
			return;
		}
		// R1 F4 + Wave 2 S-M7: nulls, non-content schemes (file:, http:, …), and
		// Mammut's own content providers (*.fileprovider, *.self_update_provider)
		// never cross the external share boundary.
		mediaUris=ShareBoundary.sanitize(mediaUris, getPackageName());
		mediaUris=dropOwnResolvedProviders(mediaUris);

		Bundle args=new Bundle();
		args.putString("account", accountID);
		if(!TextUtils.isEmpty(text))
			args.putString("prefilledText", text);
		if(mediaUris!=null && !mediaUris.isEmpty())
			args.putParcelableArrayList("mediaAttachments", toArrayList(mediaUris));
		Fragment fragment=new ComposeFragment();
		fragment.setArguments(args);
		showFragmentClearingBackStack(fragment);
	}

	private List<Uri> dropOwnResolvedProviders(List<Uri> uris){
		if(uris==null || uris.isEmpty())
			return uris;
		PackageManager pm=getPackageManager();
		String ownPackage=getPackageName();
		if(pm==null || ownPackage==null || ownPackage.isEmpty())
			return Collections.emptyList();
		ArrayList<Uri> out=new ArrayList<>(uris.size());
		for(Uri uri:uris){
			String hostAuthority=ShareBoundary.stripUserId(uri.getAuthority());
			if(hostAuthority==null || hostAuthority.isEmpty())
				continue;
			ProviderInfo providerInfo=PackageManagerCompat.resolveContentProvider(pm, hostAuthority, 0);
			if(providerInfo!=null && ownPackage.equals(providerInfo.packageName))
				continue;
			out.add(uri);
		}
		return out;
	}

	private static List<Uri> getClipDataUris(Intent intent){
		ClipData clipData=intent.getClipData();
		if(clipData==null)
			return null;
		ArrayList<Uri> uris=new ArrayList<>(clipData.getItemCount());
		for(int i=0;i<clipData.getItemCount();i++){
			ClipData.Item item=clipData.getItemAt(i);
			uris.add(item.getUri());
		}
		return uris;
	}

	/**
	 * Audit R1 F4/S1.1 — the pure decisions behind external share intake:
	 * which schemes cross the boundary, and EXTRA_STREAM's precedence over
	 * ClipData. Kept free of Android calls so a plain JVM can pin them.
	 */
	static class ShareBoundary{
		/** content: only; file: and every other scheme are rejected. */
		static boolean acceptsScheme(String scheme){
			return "content".equals(scheme);
		}

		/** Strips any leading <userId>@ prefix the way Android's ContentResolver does. */
		static String stripUserId(String authority){
			if(authority==null)
				return null;
			int at=authority.lastIndexOf('@');
			return at>=0 ? authority.substring(at+1) : authority;
		}

		/**
		 * Rejects malformed '@' prefixes and our own app authorities (including numeric user-ID
		 * prefixed forms used by ContentResolver) so an external app cannot use Mammut as a
		 * confused deputy, while allowing legitimate cross-profile external shares.
		 */
		static boolean acceptsAuthority(String authority, String ownPackageName){
			if(authority==null || authority.isEmpty())
				return false;
			String hostAuthority=authority;
			int at=authority.indexOf('@');
			if(at>=0){
				if(at==0 || authority.indexOf('@', at+1)>=0)
					return false;
				for(int i=0; i<at; i++){
					char c=authority.charAt(i);
					if(c<'0' || c>'9')
						return false;
				}
				hostAuthority=stripUserId(authority);
				if(hostAuthority==null || hostAuthority.isEmpty())
					return false;
			}
			if(ownPackageName!=null && !ownPackageName.isEmpty()){
				String normalizedAuthority=hostAuthority.toLowerCase(Locale.ROOT);
				String normalizedOwn=ownPackageName.toLowerCase(Locale.ROOT);
				if(normalizedAuthority.equals(normalizedOwn) || normalizedAuthority.startsWith(normalizedOwn+"."))
					return false;
			}
			return true;
		}

		/** EXTRA_STREAM wins when present and non-empty; ClipData is the fallback. */
		static <T> List<T> preferExtraStream(List<T> extraStream, List<T> clipData){
			return extraStream!=null && !extraStream.isEmpty() ? extraStream : clipData;
		}

		/** Drops nulls, non-content URIs, and URIs targeting Mammut's own providers. */
		static List<Uri> sanitize(List<Uri> uris, String ownPackageName){
			if(uris==null)
				return null;
			ArrayList<Uri> out=new ArrayList<>(uris.size());
			for(Uri uri:uris){
				if(uri!=null && acceptsScheme(uri.getScheme())
						&& acceptsAuthority(uri.getAuthority(), ownPackageName)
						&& acceptsAuthority(uri.getHost(), ownPackageName))
					out.add(uri);
			}
			return out;
		}

		static List<Uri> sanitize(List<Uri> uris){
			return sanitize(uris, null);
		}
	}

	private static <T> ArrayList<T> toArrayList(List<T> l){
		if(l instanceof ArrayList)
			return (ArrayList<T>) l;
		if(l==null)
			return null;
		return new ArrayList<>(l);
	}
}
