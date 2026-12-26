package com.pridefulapps.ads

/**
 * Put this on an Activity or Fragment class to keep app open ads away when the user returns to it:
 * `class PaymentFragment : Fragment(), NoAppOpenAds`.
 *
 * A Fragment counts only while the user really sees it: not when it is hidden, or a page that is not in front.
 */
interface NoAppOpenAds

/**
 * No ads at all while the user sees this Activity or Fragment. Other Fragments of the same Activity keep theirs.
 * A banner that belongs to the Activity is hidden for that time and comes back without a new request.
 */
interface NoAds : NoAppOpenAds
