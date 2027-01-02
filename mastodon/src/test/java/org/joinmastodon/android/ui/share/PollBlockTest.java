package org.joinmastodon.android.ui.share;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PollBlockTest{

	//region Percentage rounding

	@Test
	public void zeroVotesIsZeroPercent(){
		assertEquals(0, PollBlock.percentage(0, 10));
		assertEquals(0, PollBlock.barWidth(0, 968));
	}

	@Test
	public void zeroTotalIsZeroPercent(){
		// No votes yet: no division, no NaN, no leader.
		assertEquals(0, PollBlock.percentage(5, 0));
		assertEquals(0, PollBlock.percentage(0, 0));
	}

	@Test
	public void thirdRoundsDown(){
		assertEquals(33, PollBlock.percentage(1, 3));
	}

	@Test
	public void twoThirdsRoundsUp(){
		assertEquals(67, PollBlock.percentage(2, 3));
	}

	@Test
	public void halfRoundsUp(){
		// 1/8 = 12.5% → 13 (Math.round rounds .5 toward the higher integer).
		assertEquals(13, PollBlock.percentage(1, 8));
		// 1/40 = 2.5% → 3.
		assertEquals(3, PollBlock.percentage(1, 40));
	}

	@Test
	public void exactHalfIsExact(){
		// 149/298 = exactly 50%.
		assertEquals(50, PollBlock.percentage(149, 298));
	}

	//endregion

	//region Bar geometry (driven by the printed rounded percentage)

	@Test
	public void zeroPercentBarHasZeroWidth(){
		assertEquals(0, PollBlock.barWidth(0, 968));
	}

	@Test
	public void fullPercentFillsTrack(){
		assertEquals(968, PollBlock.barWidth(100, 968));
	}

	@Test
	public void barWidthRoundsLikeThePercentage(){
		// 67% of 968 = 648.56 → 649; the label prints "67%" and the bar matches it.
		assertEquals(649, PollBlock.barWidth(67, 968));
		// 50% of 968 lands exactly.
		assertEquals(484, PollBlock.barWidth(50, 968));
		// 33% of 968 = 319.44 → 319.
		assertEquals(319, PollBlock.barWidth(33, 968));
	}

	@Test
	public void barNeverExceedsTrack(){
		assertEquals(968, PollBlock.barWidth(150, 968));
		assertEquals(0, PollBlock.barWidth(-5, 968));
		assertEquals(0, PollBlock.barWidth(50, 0));
	}

	//endregion

	//region Leaders and ties

	@Test
	public void singleOptionIsLeaderAndFullBar(){
		int[] votes={7};
		int[] pcts=PollBlock.percentages(votes, PollBlock.totalVotes(0, 7));
		assertEquals(100, pcts[0]);
		assertTrue(PollBlock.isLeader(0, votes));
		assertEquals(968, PollBlock.barWidth(pcts[0], 968));
	}

	@Test
	public void tieHasTwoLeadersWithEqualBars(){
		// Timeline precedent: every option at the maximum is highlighted.
		int[] votes={5, 5, 1};
		int total=PollBlock.totalVotes(0, 11);
		int[] pcts=PollBlock.percentages(votes, total);
		assertEquals(45, pcts[0]);
		assertEquals(45, pcts[1]);
		assertEquals(9, pcts[2]);
		assertTrue(PollBlock.isLeader(0, votes));
		assertTrue(PollBlock.isLeader(1, votes));
		assertFalse(PollBlock.isLeader(2, votes));
		assertEquals(PollBlock.barWidth(pcts[0], 968), PollBlock.barWidth(pcts[1], 968));
	}

	@Test
	public void noLeaderWhenNobodyVoted(){
		int[] votes={0, 0};
		assertFalse(PollBlock.isLeader(0, votes));
		assertFalse(PollBlock.isLeader(1, votes));
	}

	@Test
	public void totalPrefersVoters(){
		assertEquals(4, PollBlock.totalVotes(4, 9));
		assertEquals(9, PollBlock.totalVotes(0, 9));
	}

	//endregion

	//region Footer (open, closed, expiry text)

	@Test
	public void closedPollFooter(){
		assertEquals("5 votes · closed", PollBlock.footer(5, true, null, 0));
		// An expiry in the past is still just "closed".
		assertEquals("5 votes · closed", PollBlock.footer(5, true, 1000L, 2000L));
	}

	@Test
	public void openPollFooterWithExpiry(){
		long now=1_000_000L;
		assertEquals("3 votes · ends in 3 days", PollBlock.footer(3, false, now+3*86_400_000L, now));
	}

	@Test
	public void openPollFooterWithoutExpiry(){
		assertEquals("7 votes", PollBlock.footer(7, false, null, 0));
	}

	@Test
	public void timeLeftBoundaries(){
		assertEquals("less than a minute", PollBlock.timeLeft(30_000));
		assertEquals("5 minutes", PollBlock.timeLeft(5*60_000));
		assertEquals("59 minutes", PollBlock.timeLeft(59*60_000+30_000));
		assertEquals("23 hours", PollBlock.timeLeft(23*3_600_000L));
		assertEquals("1 days", PollBlock.timeLeft(25*3_600_000L));
		assertEquals("3 days", PollBlock.timeLeft(3*86_400_000L));
	}

	//endregion

	//region Bar drawing model (review M1)

	@Test
	public void zeroPercentOptionHasZeroFillWidth(){
		// The M1 regression: a 0% option must not read as a full bar.
		PollBlock.Bar[] bars=PollBlock.bars(new int[]{0, 50, 50}, new boolean[]{false, true, true}, 968);
		assertEquals(0, bars[0].fillWidth);
		assertTrue(bars[0].track);
		assertFalse(bars[0].leader);
	}

	@Test
	public void nonLeaderIsStrictlyNarrowerThanFullWidth(){
		// 60/20/20 split: the non-leaders are 194 px of 968, never the full track.
		int[] votes={6, 2, 2};
		int total=PollBlock.totalVotes(0, 10);
		int[] pcts=PollBlock.percentages(votes, total);
		boolean[] leaders={PollBlock.isLeader(0, votes), PollBlock.isLeader(1, votes), PollBlock.isLeader(2, votes)};
		PollBlock.Bar[] bars=PollBlock.bars(pcts, leaders, 968);
		// 60% of 968 = 580.8 → 581: the leader bar scales to its percentage.
		assertEquals(581, bars[0].fillWidth);
		assertEquals(PollBlock.barWidth(60, 968), bars[0].fillWidth);
		assertTrue(bars[1].fillWidth<968);
		assertTrue(bars[2].fillWidth<968);
		assertEquals(194, bars[1].fillWidth);
		assertEquals(194, bars[2].fillWidth);
	}

	@Test
	public void leaderWidthEqualsItsRoundedPercentage(){
		int[] votes={2, 1};
		int total=PollBlock.totalVotes(0, 3);
		int[] pcts=PollBlock.percentages(votes, total);
		boolean[] leaders={PollBlock.isLeader(0, votes), PollBlock.isLeader(1, votes)};
		PollBlock.Bar[] bars=PollBlock.bars(pcts, leaders, 968);
		// 67% of 968 = 648.56 → 649; same value the label prints.
		assertEquals(67, bars[0].percentage);
		assertEquals(649, bars[0].fillWidth);
		assertEquals(Math.round(968*67/100f), bars[0].fillWidth);
	}

	@Test
	public void noEntryDescribesAFullWidthNonLeaderFill(){
		int[] votes={5, 5, 1, 0};
		int total=PollBlock.totalVotes(0, 11);
		int[] pcts=PollBlock.percentages(votes, total);
		boolean[] leaders={PollBlock.isLeader(0, votes), PollBlock.isLeader(1, votes), PollBlock.isLeader(2, votes), PollBlock.isLeader(3, votes)};
		PollBlock.Bar[] bars=PollBlock.bars(pcts, leaders, 968);
		for(PollBlock.Bar bar:bars){
			assertTrue(bar.track);
			if(!bar.leader)
				assertTrue("non-leader fill "+bar.fillWidth+" must be < track 968", bar.fillWidth<968);
		}
	}

	@Test
	public void pathologicalNonLeaderIsClampedBelowFullWidth(){
		// Unreachable with real votes (a non-leader is below the maximum and so
		// cannot round to 100% while a leader exists), but the model must keep
		// the invariant total regardless of the inputs.
		PollBlock.Bar[] bars=PollBlock.bars(new int[]{100, 100}, new boolean[]{true, false}, 968);
		assertEquals(968, bars[0].fillWidth);
		assertEquals(967, bars[1].fillWidth);
		assertFalse(bars[1].leader);
	}

	@Test
	public void everyOptionDrawsAnEmptyTrack(){
		PollBlock.Bar[] bars=PollBlock.bars(new int[]{45, 45, 9, 0}, new boolean[]{true, true, false, false}, 968);
		for(PollBlock.Bar bar:bars)
			assertTrue(bar.track);
	}

	//endregion

	//region Poll question truncation

	@Test
	public void nonOverflowingPollIsNotTruncated(){
		List<Integer> paragraphs=Arrays.asList(120, 160);
		PollBlock.QuestionTruncation plan=PollBlock.planQuestionTruncation(
				1200, 8000, 320, 24, paragraphs, 44, 50, 40);
		assertFalse(plan.truncated);
		assertEquals(2, plan.paragraphsIncluded);
		assertEquals(0, plan.clampMaxLines);
		assertFalse(plan.dropQuestion);
		assertFalse(plan.showEllipsis);
		assertFalse(plan.showContinueLine);
		assertTrue(plan.keepQuestionGap);
	}

	@Test
	public void multiParagraphPollOverflowSelectsFittingPrefixAndFitsCap(){
		// Total card is 9200 px (> 8000); current question is 7000 px, non-question card is 2200 px.
		// Budget = 8000 - 2200 - 50 - 40 = 5710 px.
		// Paragraphs: 2000 + 44 + 2500 = 4544 <= 5710; + 44 + 2412 = 7000 > 5710 -> 2 paragraphs fit.
		List<Integer> paragraphs=Arrays.asList(2000, 2500, 2412);
		PollBlock.QuestionTruncation plan=PollBlock.planQuestionTruncation(
				9200, 8000, 7000, 24, paragraphs, 44, 50, 40);
		assertTrue(plan.truncated);
		assertEquals(2, plan.paragraphsIncluded);
		assertEquals(0, plan.clampMaxLines);
		assertFalse(plan.dropQuestion);
		assertTrue(plan.showEllipsis);
		assertTrue(plan.showContinueLine);
		assertTrue(plan.keepQuestionGap);
		assertEquals(5710, plan.questionBudget);

		int oldPollHeight=7000+24+400;
		int newQuestionHeight=2000+44+2500;
		int newPollHeight=PollBlock.adjustedPollHeight(oldPollHeight, 7000, newQuestionHeight, 24, true, 50, 40);
		assertEquals(newQuestionHeight+50+40+24+400, newPollHeight);
		int finalCardHeight=9200-oldPollHeight+newPollHeight;
		assertTrue("final card height "+finalCardHeight+" must be <= 8000", finalCardHeight<=8000);
	}

	@Test
	public void singleParagraphPollOverflowClampsMaxLines(){
		// Single 7500 px paragraph; non-question card is 1500 px.
		// Budget = 8000 - 1500 - 50 - 40 = 6410 px.
		// Line height = 44 px -> maxLines = 6410 / 44 = 145.
		List<Integer> paragraphs=Collections.singletonList(7500);
		PollBlock.QuestionTruncation plan=PollBlock.planQuestionTruncation(
				9000, 8000, 7500, 24, paragraphs, 44, 50, 40);
		assertTrue(plan.truncated);
		assertEquals(0, plan.paragraphsIncluded);
		assertEquals(145, plan.clampMaxLines);
		assertFalse(plan.dropQuestion);
		assertTrue(plan.showEllipsis);
		assertTrue(plan.showContinueLine);
		assertTrue(plan.keepQuestionGap);

		int clampedHeight=plan.clampMaxLines*44;
		int oldPollHeight=7500+24+300;
		int newPollHeight=PollBlock.adjustedPollHeight(oldPollHeight, 7500, clampedHeight, 24, true, 50, 40);
		int finalCardHeight=9000-oldPollHeight+newPollHeight;
		assertTrue("final card height "+finalCardHeight+" must be <= 8000", finalCardHeight<=8000);
	}

	@Test
	public void tinyPositiveBudgetDropsQuestionButKeepsIndicatorsWithinCap(){
		// Non-question card is 7890 px; budget = 8000 - 7890 - 50 - 40 = 20 px (< 44 px line height).
		List<Integer> paragraphs=Collections.singletonList(500);
		PollBlock.QuestionTruncation plan=PollBlock.planQuestionTruncation(
				8390, 8000, 500, 24, paragraphs, 44, 50, 40);
		assertTrue(plan.truncated);
		assertEquals(0, plan.paragraphsIncluded);
		assertEquals(0, plan.clampMaxLines);
		assertTrue(plan.dropQuestion);
		assertTrue(plan.showEllipsis);
		assertTrue(plan.showContinueLine);
		assertTrue(plan.keepQuestionGap);

		int oldPollHeight=500+24+6000;
		int newPollHeight=PollBlock.adjustedPollHeight(oldPollHeight, 500, 0, 24, true, 50, 40);
		int finalCardHeight=8390-oldPollHeight+newPollHeight;
		assertEquals(7980, finalCardHeight);
		assertTrue(finalCardHeight<=8000);
	}

	@Test
	public void negativeBudgetDropsEllipsisAndKeepsContinueLineWhenItFits(){
		// Non-question card is 7950 px; budget = 8000 - 7950 - 50 - 40 = -40 px.
		// Without question and ellipsis, 7950 + 40 = 7990 <= 8000.
		List<Integer> paragraphs=Collections.singletonList(400);
		PollBlock.QuestionTruncation plan=PollBlock.planQuestionTruncation(
				8350, 8000, 400, 24, paragraphs, 44, 50, 40);
		assertTrue(plan.truncated);
		assertTrue(plan.dropQuestion);
		assertFalse(plan.showEllipsis);
		assertTrue(plan.showContinueLine);
		assertTrue(plan.keepQuestionGap);

		int oldPollHeight=400+24+6000;
		int newPollHeight=PollBlock.adjustedPollHeight(oldPollHeight, 400, 0, 24, true, 0, 40);
		int finalCardHeight=8350-oldPollHeight+newPollHeight;
		assertEquals(7990, finalCardHeight);
		assertTrue(finalCardHeight<=8000);
	}

	@Test
	public void severeNegativeBudgetDropsQuestionIndicatorsAndGap(){
		// Non-question card (including 24 px questionGap) is 8010 px; even continueLine won't fit.
		// Dropping question, indicators, and 24 px gap brings card height down to 7986 <= 8000.
		List<Integer> paragraphs=Collections.singletonList(400);
		PollBlock.QuestionTruncation plan=PollBlock.planQuestionTruncation(
				8410, 8000, 400, 24, paragraphs, 44, 50, 40);
		assertTrue(plan.truncated);
		assertTrue(plan.dropQuestion);
		assertFalse(plan.showEllipsis);
		assertFalse(plan.showContinueLine);
		assertFalse(plan.keepQuestionGap);

		int oldPollHeight=400+24+6500;
		int newPollHeight=PollBlock.adjustedPollHeight(oldPollHeight, 400, 0, 24, false, 0, 0);
		assertEquals(6500, newPollHeight);
		int finalCardHeight=8410-oldPollHeight+newPollHeight;
		assertEquals(7986, finalCardHeight);
		assertTrue(finalCardHeight<=8000);
	}

	//endregion
}
