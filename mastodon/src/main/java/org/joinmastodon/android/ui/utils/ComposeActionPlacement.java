package org.joinmastodon.android.ui.utils;

/**
 * MAMMUT: pure placement and spacing decisions for the composer's optional
 * bottom-bar publish and schedule actions. Kept free of Android Views so the
 * rules are unit-testable on the JVM.
 */
public final class ComposeActionPlacement{
	private ComposeActionPlacement(){}

	/** Whether publish/schedule actions live in the top toolbar options menu. */
	public static boolean showTopToolbarActions(boolean actionsAtBottom){
		return !actionsAtBottom;
	}

	/** Whether the primary publish/save button lives in the composer bottom bar. */
	public static boolean showBottomPublishButton(boolean actionsAtBottom){
		return actionsAtBottom;
	}

	/**
	 * Whether the schedule button lives in the composer bottom bar.
	 * Scheduling is unavailable while editing an existing post.
	 */
	public static boolean showBottomScheduleButton(boolean actionsAtBottom, boolean isEditing){
		return actionsAtBottom && !isEditing;
	}

	/** Start margin (dp) before the first composer tool button in the bottom bar. */
	public static int toolStripStartMarginDp(boolean actionsAtBottom){
		return actionsAtBottom ? 8 : 12;
	}

	/** Trailing gap (dp) after each composer tool button in the bottom bar. */
	public static int toolButtonGapDp(boolean actionsAtBottom){
		return actionsAtBottom ? 4 : 12;
	}

	/** Trailing margin (dp) after the character counter in the bottom bar. */
	public static int charCounterEndMarginDp(boolean actionsAtBottom){
		return actionsAtBottom ? 8 : 16;
	}

	/**
	 * Mirrors ComposeFragment's scheduling rule: with extra thread segments, the
	 * schedule button stays enabled so tapping it explains why threads can't be scheduled.
	 */
	public static boolean isScheduleEnabled(boolean canPublish, boolean hasExtraSegments){
		return canPublish || hasExtraSegments;
	}
}
