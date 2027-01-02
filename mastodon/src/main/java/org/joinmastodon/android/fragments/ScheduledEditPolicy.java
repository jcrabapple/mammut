package org.joinmastodon.android.fragments;

import androidx.annotation.Nullable;

import org.joinmastodon.android.model.Attachment;
import org.joinmastodon.android.model.ScheduledStatus;
import org.joinmastodon.android.model.StatusPrivacy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure-Java decision logic for editing a scheduled post in {@link ComposeFragment}.
 * Kept free of Android views so every diffing and routing rule is unit-testable on the JVM.
 */
public final class ScheduledEditPolicy{
	private ScheduledEditPolicy(){}

	public enum SaveAction{
		NO_OP,
		UPDATE_TIME_ONLY,
		REPLACE_CONTENT
	}

	public static final class PollSnapshot{
		public final List<String> options;
		public final int expiresIn;
		public final boolean multiple;

		public PollSnapshot(List<String> options, int expiresIn, boolean multiple){
			this.options=options!=null ? List.copyOf(options) : List.of();
			this.expiresIn=expiresIn;
			this.multiple=multiple;
		}

		@Override
		public boolean equals(Object o){
			if(this==o)
				return true;
			if(!(o instanceof PollSnapshot that))
				return false;
			return expiresIn==that.expiresIn
					&& multiple==that.multiple
					&& Objects.equals(options, that.options);
		}

		@Override
		public int hashCode(){
			return Objects.hash(options, expiresIn, multiple);
		}
	}

	public static final class Snapshot{
		public final String text;
		public final String spoilerText;
		public final boolean sensitive;
		public final StatusPrivacy visibility;
		@Nullable
		public final String language;
		public final List<String> mediaIds;
		public final boolean mediaMetadataChanged;
		@Nullable
		public final PollSnapshot poll;
		@Nullable
		public final Instant scheduledAt;

		public Snapshot(
				@Nullable String text,
				@Nullable String spoilerText,
				boolean sensitive,
				@Nullable StatusPrivacy visibility,
				@Nullable String language,
				@Nullable List<String> mediaIds,
				boolean mediaMetadataChanged,
				@Nullable PollSnapshot poll,
				@Nullable Instant scheduledAt
		){
			this.text=text!=null ? text : "";
			this.spoilerText=spoilerText!=null ? spoilerText : "";
			this.sensitive=sensitive || !this.spoilerText.isEmpty();
			this.visibility=visibility!=null ? visibility : StatusPrivacy.PUBLIC;
			this.language=normalizeLanguage(language);
			this.mediaIds=mediaIds!=null ? List.copyOf(mediaIds) : List.of();
			this.mediaMetadataChanged=mediaMetadataChanged;
			this.poll=poll;
			this.scheduledAt=scheduledAt;
		}
	}

	public static Snapshot fromScheduledStatus(ScheduledStatus status){
		ScheduledStatus.Params params=status!=null ? status.params : null;
		String text=params!=null ? params.text : "";
		String spoilerText=params!=null ? params.spoilerText : "";
		boolean sensitive=params!=null && params.sensitive;
		StatusPrivacy visibility=params!=null && params.visibility!=null ? params.visibility : StatusPrivacy.PUBLIC;
		String language=params!=null ? params.language : null;

		List<String> mediaIds=Collections.emptyList();
		if(status!=null && status.mediaAttachments!=null && !status.mediaAttachments.isEmpty()){
			ArrayList<String> ids=new ArrayList<>(status.mediaAttachments.size());
			for(Attachment att:status.mediaAttachments){
				if(att!=null && att.id!=null)
					ids.add(att.id);
			}
			mediaIds=ids;
		}else if(params!=null && params.mediaIds!=null && !params.mediaIds.isEmpty()){
			mediaIds=params.mediaIds;
		}

		PollSnapshot poll=null;
		if(params!=null && params.poll!=null && params.poll.options!=null && !params.poll.options.isEmpty()){
			ArrayList<String> trimmedOptions=new ArrayList<>(params.poll.options.size());
			for(String opt:params.poll.options){
				if(opt!=null){
					String t=opt.trim();
					if(!t.isEmpty())
						trimmedOptions.add(t);
				}
			}
			poll=new PollSnapshot(trimmedOptions, parsePollExpiresIn(params.poll.expiresIn), params.poll.multiple);
		}

		return new Snapshot(
				text,
				spoilerText,
				sensitive,
				visibility,
				language,
				mediaIds,
				false,
				poll,
				status!=null ? status.scheduledAt : null
		);
	}

	public static int parsePollExpiresIn(@Nullable String raw){
		if(raw!=null){
			try{
				int parsed=Integer.parseInt(raw.trim());
				if(parsed>0)
					return parsed;
			}catch(NumberFormatException ignored){}
		}
		return 24*3600;
	}

	public static boolean hasContentChanges(Snapshot original, Snapshot current){
		if(!Objects.equals(original.text, current.text))
			return true;
		if(!Objects.equals(original.spoilerText, current.spoilerText))
			return true;
		if(original.sensitive!=current.sensitive)
			return true;
		if(original.visibility!=current.visibility)
			return true;
		if(!Objects.equals(original.language, current.language))
			return true;
		if(!Objects.equals(original.mediaIds, current.mediaIds))
			return true;
		if(current.mediaMetadataChanged)
			return true;
		return !Objects.equals(original.poll, current.poll);
	}

	public static boolean hasTimeChanged(Snapshot original, Snapshot current){
		return !Objects.equals(original.scheduledAt, current.scheduledAt);
	}

	public static boolean hasChanges(Snapshot original, Snapshot current){
		return hasContentChanges(original, current) || hasTimeChanged(original, current);
	}

	public static SaveAction decideSaveAction(Snapshot original, Snapshot current){
		if(hasContentChanges(original, current))
			return SaveAction.REPLACE_CONTENT;
		if(hasTimeChanged(original, current))
			return SaveAction.UPDATE_TIME_ONLY;
		return SaveAction.NO_OP;
	}

	/**
	 * Resolves the initial instant for pre-filling the schedule date/time pickers.
	 * Uses {@code initial} when non-null, falling back to {@code fallback} otherwise.
	 */
	public static Instant resolvePickerInitialInstant(@Nullable Instant initial, Instant fallback){
		return initial!=null ? initial : fallback;
	}

	@Nullable
	private static String normalizeLanguage(@Nullable String language){
		if(language==null)
			return null;
		String trimmed=language.trim();
		return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
	}
}
