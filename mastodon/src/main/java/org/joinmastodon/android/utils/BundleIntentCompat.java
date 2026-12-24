package org.joinmastodon.android.utils;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.EnumSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Internal Android 13 (API 33) compatibility helpers for {@link Bundle} and {@link Intent}
 * parcelable and serializable getters.
 */
public final class BundleIntentCompat{
	private BundleIntentCompat(){}

	@Nullable
	public static <T extends Parcelable> T getParcelable(@Nullable Bundle bundle, @Nullable String key, @NonNull Class<T> clazz){
		if(bundle==null || key==null)
			return null;
		if(useTypedApi(Build.VERSION.SDK_INT))
			return bundle.getParcelable(key, clazz);
		@SuppressWarnings("deprecation")
		Parcelable value=bundle.getParcelable(key);
		return castValue(value, clazz);
	}

	@Nullable
	public static <T extends Parcelable> ArrayList<T> getParcelableArrayList(@Nullable Bundle bundle, @Nullable String key, @NonNull Class<T> clazz){
		if(bundle==null || key==null)
			return null;
		if(useTypedApi(Build.VERSION.SDK_INT))
			return bundle.getParcelableArrayList(key, clazz);
		@SuppressWarnings("deprecation")
		ArrayList<Parcelable> list=bundle.getParcelableArrayList(key);
		return castParcelableArrayList(list, clazz);
	}

	@Nullable
	public static <T extends Serializable> T getSerializable(@Nullable Bundle bundle, @Nullable String key, @NonNull Class<T> clazz){
		if(bundle==null || key==null)
			return null;
		if(useTypedApi(Build.VERSION.SDK_INT))
			return bundle.getSerializable(key, clazz);
		@SuppressWarnings("deprecation")
		Serializable value=bundle.getSerializable(key);
		return castValue(value, clazz);
	}

	@Nullable
	public static <E extends Enum<E>> EnumSet<E> getEnumSet(@Nullable Bundle bundle, @Nullable String key, @NonNull Class<E> enumClass){
		EnumSet<?> raw=getSerializable(bundle, key, EnumSet.class);
		return toTypedEnumSet(raw, enumClass);
	}

	@Nullable
	public static <T extends Parcelable> T getParcelableExtra(@Nullable Intent intent, @Nullable String name, @NonNull Class<T> clazz){
		if(intent==null || name==null)
			return null;
		if(useTypedApi(Build.VERSION.SDK_INT))
			return intent.getParcelableExtra(name, clazz);
		@SuppressWarnings("deprecation")
		Parcelable value=intent.getParcelableExtra(name);
		return castValue(value, clazz);
	}

	@Nullable
	public static <T extends Parcelable> ArrayList<T> getParcelableArrayListExtra(@Nullable Intent intent, @Nullable String name, @NonNull Class<T> clazz){
		if(intent==null || name==null)
			return null;
		if(useTypedApi(Build.VERSION.SDK_INT))
			return intent.getParcelableArrayListExtra(name, clazz);
		@SuppressWarnings("deprecation")
		ArrayList<Parcelable> list=intent.getParcelableArrayListExtra(name);
		return castParcelableArrayList(list, clazz);
	}

	static boolean useTypedApi(int sdkInt){
		return sdkInt>=Build.VERSION_CODES.TIRAMISU;
	}

	@Nullable
	static <T> T castValue(@Nullable Object value, @NonNull Class<T> clazz){
		return clazz.isInstance(value) ? clazz.cast(value) : null;
	}

	@Nullable
	static <T extends Parcelable> ArrayList<T> castParcelableArrayList(@Nullable ArrayList<? extends Parcelable> list, @NonNull Class<T> clazz){
		if(list==null)
			return null;
		ArrayList<T> result=new ArrayList<>(list.size());
		for(Parcelable item:list){
			if(item==null){
				result.add(null);
			}else if(clazz.isInstance(item)){
				result.add(clazz.cast(item));
			}else{
				return null;
			}
		}
		return result;
	}

	@Nullable
	static <E extends Enum<E>> EnumSet<E> toTypedEnumSet(@Nullable EnumSet<?> raw, @NonNull Class<E> enumClass){
		if(raw==null)
			return null;
		EnumSet<E> result=EnumSet.noneOf(enumClass);
		for(Object item:raw){
			if(!enumClass.isInstance(item))
				return null;
			result.add(enumClass.cast(item));
		}
		return result;
	}
}
