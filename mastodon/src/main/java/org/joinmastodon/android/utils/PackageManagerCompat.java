package org.joinmastodon.android.utils;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Platform compatibility helpers for {@link PackageManager} queries whose integer-flag
 * overloads were deprecated in Android 13 (API 33, {@link Build.VERSION_CODES#TIRAMISU}).
 *
 * <p>Uses typed {@code PackageManager.*Flags} overloads on API 33+ and isolates the
 * deprecated integer-flag fallbacks strictly behind pre-API 33 guards.
 */
public final class PackageManagerCompat{
	private PackageManagerCompat(){}

	@NonNull
	public static PackageInfo getPackageInfo(@NonNull PackageManager pm, @NonNull String packageName, int flags) throws PackageManager.NameNotFoundException{
		if(useTypedFlagsApi(Build.VERSION.SDK_INT))
			return pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags));
		return getPackageInfoLegacy(pm, packageName, flags);
	}

	@Nullable
	public static PackageInfo getPackageArchiveInfo(@NonNull PackageManager pm, @NonNull String archiveFilePath, int flags){
		if(useTypedFlagsApi(Build.VERSION.SDK_INT))
			return pm.getPackageArchiveInfo(archiveFilePath, PackageManager.PackageInfoFlags.of(flags));
		return getPackageArchiveInfoLegacy(pm, archiveFilePath, flags);
	}

	@NonNull
	public static ApplicationInfo getApplicationInfo(@NonNull PackageManager pm, @NonNull String packageName, int flags) throws PackageManager.NameNotFoundException{
		if(useTypedFlagsApi(Build.VERSION.SDK_INT))
			return pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(flags));
		return getApplicationInfoLegacy(pm, packageName, flags);
	}

	@Nullable
	public static ResolveInfo resolveActivity(@NonNull PackageManager pm, @NonNull Intent intent, int flags){
		if(useTypedFlagsApi(Build.VERSION.SDK_INT))
			return pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(flags));
		return resolveActivityLegacy(pm, intent, flags);
	}

	@Nullable
	public static ProviderInfo resolveContentProvider(@NonNull PackageManager pm, @NonNull String authority, int flags){
		if(useTypedFlagsApi(Build.VERSION.SDK_INT))
			return pm.resolveContentProvider(authority, PackageManager.ComponentInfoFlags.of(flags));
		return resolveContentProviderLegacy(pm, authority, flags);
	}

	static boolean useTypedFlagsApi(int sdkInt){
		return sdkInt>=Build.VERSION_CODES.TIRAMISU;
	}

	@NonNull
	@SuppressWarnings("deprecation")
	private static PackageInfo getPackageInfoLegacy(@NonNull PackageManager pm, @NonNull String packageName, int flags) throws PackageManager.NameNotFoundException{
		return pm.getPackageInfo(packageName, flags);
	}

	@Nullable
	@SuppressWarnings("deprecation")
	private static PackageInfo getPackageArchiveInfoLegacy(@NonNull PackageManager pm, @NonNull String archiveFilePath, int flags){
		return pm.getPackageArchiveInfo(archiveFilePath, flags);
	}

	@NonNull
	@SuppressWarnings("deprecation")
	private static ApplicationInfo getApplicationInfoLegacy(@NonNull PackageManager pm, @NonNull String packageName, int flags) throws PackageManager.NameNotFoundException{
		return pm.getApplicationInfo(packageName, flags);
	}

	@Nullable
	@SuppressWarnings("deprecation")
	private static ResolveInfo resolveActivityLegacy(@NonNull PackageManager pm, @NonNull Intent intent, int flags){
		return pm.resolveActivity(intent, flags);
	}

	@Nullable
	@SuppressWarnings("deprecation")
	private static ProviderInfo resolveContentProviderLegacy(@NonNull PackageManager pm, @NonNull String authority, int flags){
		return pm.resolveContentProvider(authority, flags);
	}
}
