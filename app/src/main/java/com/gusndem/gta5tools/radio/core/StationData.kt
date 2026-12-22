package com.gusndem.gta5tools.radio.core

/**
 * Embedded station maps faithfully ported from stations_data.js.
 * - 11 discrete song stations (exact slot filename + original sample count)
 * - 3 DJ mix stations (Soulwax FM, East Los FM, FlyLo FM)
 * - 1 NG-encrypted mix station (WorldWide FM / RADIO_13_JAZZ.rpf)
 * - 4 unsupported talk/adverts/news archives
 */
object StationData {
    enum class StationKind { DISCRETE, MIX, NG_MIX, UNSUPPORTED }

    data class SongSlot(val name: String, val samples: Long)

    data class MixPart(
        val awcName: String,
        val samples: Long,
        val trackIds: LongArray,
        val step: Long
    )

    data class DiscreteStation(
        val file: String,
        val friendly: String,
        val slots: List<SongSlot>
    )

    data class MixStation(
        val file: String,
        val friendly: String,
        val parts: List<MixPart>,
        val isNg: Boolean = false
    )

    data class UnsupportedStation(
        val file: String,
        val friendly: String,
        val kind: String
    )

    val DISCRETE_STATIONS: Map<String, DiscreteStation> = linkedMapOf(
        "RADIO_01_CLASS_ROCK.rpf" to DiscreteStation(
            file = "RADIO_01_CLASS_ROCK.rpf",
            friendly = "Los Santos Rock Radio",
            slots = listOf(
                SongSlot("all_the_things_she_said.awc", 11975632L),
                SongSlot("baker_street.awc", 15798301L),
                SongSlot("big_log.awc", 10127195L),
                SongSlot("black_velvet.awc", 12808192L),
                SongSlot("burning_heart.awc", 10478592L),
                SongSlot("carry_on_my_wayward_sun.awc", 15089280L),
                SongSlot("cats_in_the_cradle.awc", 10535936L),
                SongSlot("circle_in_the_sand.awc", 10717279L),
                SongSlot("coming_on_strong.awc", 10097975L),
                SongSlot("danger_zone.awc", 9801728L),
                SongSlot("dirty_white_boy.awc", 9938944L),
                SongSlot("fortunate_son.awc", 6202368L),
                SongSlot("gimme_all_your_lovin.awc", 8803328L),
                SongSlot("heartbeat.awc", 9752776L),
                SongSlot("higher_love.awc", 12928512L),
                SongSlot("hollywood_nights.awc", 10692777L),
                SongSlot("i_cant_wait.awc", 12186112L),
                SongSlot("i_dont_care_anymore.awc", 14445568L),
                SongSlot("i_wouldnt_want_to_be.awc", 9136896L),
                SongSlot("if_you_leave_me_now.awc", 9604168L),
                SongSlot("im_free.awc", 9792512L),
                SongSlot("lonely_is_the_night.awc", 10594600L),
                SongSlot("mississippi_queen.awc", 7133040L),
                SongSlot("night_moves.awc", 12061696L),
                SongSlot("ogdens_nut_gone_flake.awc", 6727168L),
                SongSlot("peace_of_mind.awc", 12783886L),
                SongSlot("photograph.awc", 10396672L),
                SongSlot("radio_ga_ga.awc", 13373440L),
                SongSlot("rain.awc", 10656768L),
                SongSlot("rockin_me.awc", 8244224L),
                SongSlot("roundabout.awc", 24302080L),
                SongSlot("saturday_nights_alright.awc", 10640932L),
                SongSlot("shadows_of_the_night.awc", 10140928L),
                SongSlot("the_breakup_song.awc", 7421639L),
                SongSlot("thirty_days_in_the_hole.awc", 9207815L),
                SongSlot("too_late_for_goodbyes.awc", 9002681L),
                SongSlot("we_built_this_city.awc", 13268261L),
                SongSlot("what_a_fool_believes.awc", 9351704L)
            )
        ),
        "RADIO_02_POP.rpf" to DiscreteStation(
            file = "RADIO_02_POP.rpf",
            friendly = "Non-Stop-Pop FM",
            slots = listOf(
                SongSlot("adult_education.awc", 12445696L),
                SongSlot("alright.awc", 10543104L),
                SongSlot("anthem.awc", 9850368L),
                SongSlot("applause.awc", 9983488L),
                SongSlot("bad_girls.awc", 10360832L),
                SongSlot("cooler_than_me.awc", 10078208L),
                SongSlot("days_go_by.awc", 13923328L),
                SongSlot("dont_wanna_fall_in_love.awc", 9691136L),
                SongSlot("everything_she_wants.awc", 10615808L),
                SongSlot("feel_good_inc.awc", 10610233L),
                SongSlot("gimme_more.awc", 9883136L),
                SongSlot("glamorous.awc", 10899968L),
                SongSlot("i_want_it_that_way.awc", 10076862L),
                SongSlot("kids.awc", 12373136L),
                SongSlot("lady_hear_me_tonight.awc", 9777152L),
                SongSlot("lets_go_all_the_way.awc", 10487808L),
                SongSlot("living_in_a_box.awc", 8548352L),
                SongSlot("me_and_you.awc", 9123840L),
                SongSlot("meet_me_halfway.awc", 11939238L),
                SongSlot("midnight_city.awc", 9773056L),
                SongSlot("moves_like_jagger.awc", 9625588L),
                SongSlot("music_sounds_better_with_you.awc", 11183104L),
                SongSlot("new_sensation.awc", 10512767L),
                SongSlot("on_our_own.awc", 12214272L),
                SongSlot("one_thing.awc", 10217949L),
                SongSlot("only_girl_in_the_world.awc", 11081908L),
                SongSlot("promises_promises.awc", 10506752L),
                SongSlot("pure_shores.awc", 11041792L),
                SongSlot("rythm_of_the_night.awc", 9755620L),
                SongSlot("scandalous.awc", 11015936L),
                SongSlot("send_me_an_angel.awc", 10952704L),
                SongSlot("six_underground.awc", 10158913L),
                SongSlot("smalltown_boy.awc", 12513213L),
                SongSlot("something_got_me_started_remix.awc", 10633216L),
                SongSlot("tape_loop.awc", 10139648L),
                SongSlot("tell_to_my_heart.awc", 9830400L),
                SongSlot("tennis_court.awc", 9466880L),
                SongSlot("the_time_is_now.awc", 10227712L),
                SongSlot("wait.awc", 8868352L),
                SongSlot("west_end_girls.awc", 9982604L),
                SongSlot("with_every_heartbeat.awc", 10708992L),
                SongSlot("work.awc", 8959232L)
            )
        ),
        "RADIO_03_HIPHOP_NEW.rpf" to DiscreteStation(
            file = "RADIO_03_HIPHOP_NEW.rpf",
            friendly = "Radio Los Santos",
            slots = listOf(
                SongSlot("adhd.awc", 9541632L),
                SongSlot("ali_bomaye.awc", 13121024L),
                SongSlot("bad_news.awc", 6511616L),
                SongSlot("bassheads.awc", 7440896L),
                SongSlot("bugatti.awc", 12722944L),
                SongSlot("collard_greens.awc", 12967113L),
                SongSlot("do_it_big.awc", 9741463L),
                SongSlot("easily.awc", 12969901L),
                SongSlot("everyday.awc", 8321834L),
                SongSlot("hold_up.awc", 10155520L),
                SongSlot("hood_gone_love_it.awc", 10918912L),
                SongSlot("how_it_was.awc", 10491136L),
                SongSlot("hunnid_stax.awc", 8990336L),
                SongSlot("i_cant_wait_scooter.awc", 8469696L),
                SongSlot("illuminate.awc", 13105664L),
                SongSlot("im_a_real_one.awc", 7909888L),
                SongSlot("kush_coma.awc", 11558272L),
                SongSlot("life_of_a_mack.awc", 8685568L),
                SongSlot("millions.awc", 11347066L),
                SongSlot("r_cali.awc", 6497792L),
                SongSlot("relaxin.awc", 8422675L),
                SongSlot("say_that_then.awc", 7888896L),
                SongSlot("sellin_dope.awc", 11753472L),
                SongSlot("slow_down.awc", 9493952L),
                SongSlot("smokin_and_ridin.awc", 9617152L),
                SongSlot("still_livin.awc", 9305699L),
                SongSlot("swimming_pools.awc", 10031104L),
                SongSlot("too_hood.awc", 9908224L),
                SongSlot("upper_echelon.awc", 8226176L),
                SongSlot("work_ferg.awc", 7966080L),
                SongSlot("work_young_scooter.awc", 13258240L)
            )
        ),
        "RADIO_04_PUNK.rpf" to DiscreteStation(
            file = "RADIO_04_PUNK.rpf",
            friendly = "Channel X",
            slots = listOf(
                SongSlot("amoeba.awc", 8775552L),
                SongSlot("blown_away.awc", 7954944L),
                SongSlot("bored_of_you.awc", 4976640L),
                SongSlot("dont_need_society.awc", 4244480L),
                SongSlot("dont_push_me_around.awc", 6758400L),
                SongSlot("john_wayne.awc", 5725696L),
                SongSlot("lexicon_devil.awc", 5950648L),
                SongSlot("life_of_crime.awc", 6319616L),
                SongSlot("linda_blair.awc", 5828096L),
                SongSlot("los_angeles.awc", 6664192L),
                SongSlot("my_war.awc", 10777600L),
                SongSlot("pervert.awc", 5073920L),
                SongSlot("rock_house.awc", 7003203L),
                SongSlot("silent_majority.awc", 5749760L),
                SongSlot("subliminal.awc", 8834048L),
                SongSlot("the_enemy.awc", 8060928L),
                SongSlot("the_mouth_dont_stop.awc", 6097344L),
                SongSlot("whats_next.awc", 6092584L)
            )
        ),
        "RADIO_06_COUNTRY.rpf" to DiscreteStation(
            file = "RADIO_06_COUNTRY.rpf",
            friendly = "Rebel Radio",
            slots = listOf(
                SongSlot("are_you_sure_hank.awc", 7585792L),
                SongSlot("cant_hardly_stand.awc", 7790592L),
                SongSlot("convoy.awc", 10054144L),
                SongSlot("crazy_arms.awc", 7092463L),
                SongSlot("dippin_snuff.awc", 7381624L),
                SongSlot("divorce.awc", 8329984L),
                SongSlot("get_outta_my_car.awc", 10244096L),
                SongSlot("get_with_it.awc", 5540864L),
                SongSlot("highway_man.awc", 8442400L),
                SongSlot("i_aint_living_long_like_this.awc", 9970688L),
                SongSlot("if_want_to_get_heaven.awc", 8780288L),
                SongSlot("it_dont_hurt_anymore.awc", 7848008L),
                SongSlot("it_wont_be_long_hating_you.awc", 6915072L),
                SongSlot("she_made_toothpicks_out_of_me.awc", 6223573L),
                SongSlot("the_general_lee.awc", 7712768L),
                SongSlot("whiskey_river.awc", 10574336L),
                SongSlot("you_took_all_the_ramblin_out.awc", 6059407L)
            )
        ),
        "RADIO_09_HIPHOP_OLD.rpf" to DiscreteStation(
            file = "RADIO_09_HIPHOP_OLD.rpf",
            friendly = "West Coast Classics",
            slots = listOf(
                SongSlot("afro_puffs.awc", 13276160L),
                SongSlot("ambitionz_az_a_ridah.awc", 13051904L),
                SongSlot("appetite_for_destruction.awc", 8731648L),
                SongSlot("ballad_of_a_menace.awc", 12478464L),
                SongSlot("bow_down.awc", 9924024L),
                SongSlot("c_walk.awc", 10620396L),
                SongSlot("captain_save_a_hoe.awc", 11129856L),
                SongSlot("dollaz_and_sense.awc", 11329536L),
                SongSlot("first_of_the_month.awc", 13576192L),
                SongSlot("gangsta_gangsta.awc", 10754048L),
                SongSlot("gin_and_juice.awc", 9784320L),
                SongSlot("i_got_five_on_it.awc", 11694848L),
                SongSlot("late_night_hype.awc", 11791360L),
                SongSlot("like_a_piano.awc", 10648576L),
                SongSlot("mind_playing_tricks.awc", 13370368L),
                SongSlot("no_more_questions.awc", 10853888L),
                SongSlot("nothin_but_the_cavi_hit.awc", 9666560L),
                SongSlot("servin_em_heat.awc", 12131328L),
                SongSlot("sherm_stick.awc", 8667970L),
                SongSlot("so_you_want_to_be_a_gangster.awc", 9194496L),
                SongSlot("still_d_r_e.awc", 11434496L),
                SongSlot("straight_up_menace.awc", 10540032L),
                SongSlot("the_murda_show.awc", 10903552L),
                SongSlot("the_next_episode.awc", 7714430L),
                SongSlot("this_dj.awc", 9235456L),
                SongSlot("we_roll_deep.awc", 10403840L),
                SongSlot("what_would_you_do.awc", 9788416L),
                SongSlot("what_you_wanna_do.awc", 10952704L),
                SongSlot("you_know_how_we_do.awc", 9950208L)
            )
        ),
        "RADIO_12_REGGAE.rpf" to DiscreteStation(
            file = "RADIO_12_REGGAE.rpf",
            friendly = "Blue Ark",
            slots = listOf(
                SongSlot("addi_truth.awc", 8667236L),
                SongSlot("chapter3.awc", 9710592L),
                SongSlot("crazy_girl.awc", 9176064L),
                SongSlot("disco_devil.awc", 13200384L),
                SongSlot("grumblin_dub.awc", 9681248L),
                SongSlot("gun_shot_a_fire.awc", 9438208L),
                SongSlot("i_am_a_madman.awc", 11513638L),
                SongSlot("kingston_be_wise.awc", 10371072L),
                SongSlot("kingston_town.awc", 9441040L),
                SongSlot("loyals.awc", 6983680L),
                SongSlot("money_come_money_go.awc", 12642304L),
                SongSlot("money_in_my_pocket.awc", 9892864L),
                SongSlot("mr_money_man.awc", 9805312L),
                SongSlot("night_nurse.awc", 9860096L),
                SongSlot("nobody_move_get_hurt.awc", 9717760L),
                SongSlot("odd_ras.awc", 8297984L),
                SongSlot("psycho.awc", 6558720L),
                SongSlot("roast_fish_and_cornbread.awc", 10559488L),
                SongSlot("sons_of_slaves.awc", 12701184L),
                SongSlot("topic_of_the_day.awc", 9082880L),
                SongSlot("we_never_fear_dem.awc", 8005120L)
            )
        ),
        "RADIO_15_MOTOWN.rpf" to DiscreteStation(
            file = "RADIO_15_MOTOWN.rpf",
            friendly = "The Lowdown 91.1",
            slots = listOf(
                SongSlot("ashleys_roachclip.awc", 12200960L),
                SongSlot("bouncy_lady.awc", 10090486L),
                SongSlot("california_soul.awc", 8217600L),
                SongSlot("changin.awc", 15060067L),
                SongSlot("climax.awc", 11417600L),
                SongSlot("cruisin.awc", 11347968L),
                SongSlot("do_it_til_youre_satisfied.awc", 9974784L),
                SongSlot("funny_feeling.awc", 6571520L),
                SongSlot("hercules.awc", 9979392L),
                SongSlot("i_believe_in_miracles.awc", 8301568L),
                SongSlot("i_get_lifted.awc", 7494656L),
                SongSlot("magic_mountain.awc", 7979513L),
                SongSlot("o_o_h_child.awc", 9006080L),
                SongSlot("ready_or_not.awc", 5455872L),
                SongSlot("rubber_band.awc", 12218368L),
                SongSlot("smiling_faces.awc", 9076736L),
                SongSlot("stories.awc", 6647296L),
                SongSlot("superman_lover.awc", 10353406L),
                SongSlot("the_cisco_kid.awc", 9249792L),
                SongSlot("viva_tirado.awc", 10077696L)
            )
        ),
        "RADIO_16_SILVERLAKE.rpf" to DiscreteStation(
            file = "RADIO_16_SILVERLAKE.rpf",
            friendly = "Radio Mirror Park",
            slots = listOf(
                SongSlot("always.awc", 10043392L),
                SongSlot("boogie_in_zero_gravity.awc", 10571776L),
                SongSlot("change_of_coast.awc", 8858998L),
                SongSlot("colours.awc", 9849344L),
                SongSlot("crystalfilm.awc", 11094016L),
                SongSlot("dark_matter.awc", 9458688L),
                SongSlot("do_you_believe.awc", 10366976L),
                SongSlot("dont_come_close.awc", 8849408L),
                SongSlot("feel_the_same.awc", 9691136L),
                SongSlot("flutes.awc", 11413504L),
                SongSlot("forget.awc", 10561536L),
                SongSlot("from_nowhere.awc", 10481664L),
                SongSlot("heart_in_the_pipes.awc", 10745856L),
                SongSlot("heartbreak.awc", 10424576L),
                SongSlot("high_pressure.awc", 8917381L),
                SongSlot("hold_on_holy_ghost.awc", 16680704L),
                SongSlot("in_real_life.awc", 9811381L),
                SongSlot("jasmine.awc", 10408960L),
                SongSlot("little_white_lie.awc", 8348160L),
                SongSlot("living_in_america.awc", 8796928L),
                SongSlot("lucky_boy.awc", 9953280L),
                SongSlot("mesmerized.awc", 10279713L),
                SongSlot("new_beat.awc", 11499904L),
                SongSlot("nowhere_to_go.awc", 9745408L),
                SongSlot("o_n_e.awc", 12531948L),
                SongSlot("old_love.awc", 10766336L),
                SongSlot("one_girl_one_boy.awc", 9517377L),
                SongSlot("pharaohs.awc", 10212087L),
                SongSlot("polish_girl.awc", 12577005L),
                SongSlot("psychic_city.awc", 9803776L),
                SongSlot("shine_a_light.awc", 11036672L),
                SongSlot("shooting_holes.awc", 8924672L),
                SongSlot("sleepwalking.awc", 9509888L),
                SongSlot("so_many_details.awc", 10837504L),
                SongSlot("sometimes.awc", 10328576L),
                SongSlot("strangers_in_the_wind.awc", 12186624L),
                SongSlot("the_drummer.awc", 10079232L),
                SongSlot("the_set_up.awc", 10056448L),
                SongSlot("truly_alive.awc", 12717313L),
                SongSlot("when_youre_out.awc", 12663808L)
            )
        ),
        "RADIO_17_FUNK.rpf" to DiscreteStation(
            file = "RADIO_17_FUNK.rpf",
            friendly = "Space 103.2",
            slots = listOf(
                SongSlot("back_and_forth.awc", 10444800L),
                SongSlot("cant_hold_back.awc", 11155456L),
                SongSlot("cutie_pie.awc", 9617920L),
                SongSlot("do_it_roger.awc", 14492932L),
                SongSlot("flashback.awc", 11936920L),
                SongSlot("flashlight.awc", 12102656L),
                SongSlot("funkasize_you.awc", 7603912L),
                SongSlot("give_it_to_me_baby.awc", 11347120L),
                SongSlot("gotta_get_my_hands_on_some_money.awc", 11430933L),
                SongSlot("haboglabotribin.awc", 10788864L),
                SongSlot("heart_beat.awc", 10914304L),
                SongSlot("heartbreaker.awc", 11619840L),
                SongSlot("id_rather_be_with_you.awc", 10648576L),
                SongSlot("im_in_love.awc", 12000256L),
                SongSlot("joystick.awc", 10512896L),
                SongSlot("mothership_connection.awc", 12184576L),
                SongSlot("nights_feel_like.awc", 12996352L),
                SongSlot("party_all_the_time.awc", 10115072L),
                SongSlot("skeletons.awc", 11004928L),
                SongSlot("tonight.awc", 10510336L),
                SongSlot("walking_into_sunshine.awc", 11810304L),
                SongSlot("youre_the_one_for_me.awc", 12254208L)
            )
        ),
        "RADIO_18_90S_ROCK.rpf" to DiscreteStation(
            file = "RADIO_18_90S_ROCK.rpf",
            friendly = "Vinewood Boulevard Radio",
            slots = listOf(
                SongSlot("answer_to_yourself.awc", 9277440L),
                SongSlot("black_grease.awc", 10610688L),
                SongSlot("california_girls.awc", 7670912L),
                SongSlot("cocaine.awc", 8269824L),
                SongSlot("crawling_after_you.awc", 9883648L),
                SongSlot("diddy_wah_diddy.awc", 6223542L),
                SongSlot("fall_in_line.awc", 8530944L),
                SongSlot("fire_doesnt_burn_itself.awc", 11001344L),
                SongSlot("gone_for_good.awc", 4949504L),
                SongSlot("hysteria.awc", 6947840L),
                SongSlot("next_stop.awc", 7163904L),
                SongSlot("nine_is_god.awc", 9973248L),
                SongSlot("sixpack.awc", 7174144L),
                SongSlot("sleepwalker.awc", 10054656L),
                SongSlot("the_dream.awc", 10260480L),
                SongSlot("this_mystic_decade.awc", 8723977L),
                SongSlot("turn_it_around.awc", 11250176L),
                SongSlot("used_blood.awc", 6918144L),
                SongSlot("wet_blanket.awc", 9593769L),
                SongSlot("who_needs_you.awc", 9238528L)
            )
        )
    )

    val MIX_STATIONS: Map<String, MixStation> = linkedMapOf(
        "RADIO_07_DANCE_01.rpf" to MixStation(
            file = "RADIO_07_DANCE_01.rpf",
            friendly = "Soulwax FM",
            parts = listOf(
                MixPart(
                    awcName = "soulwax_fm_final_mix_32k.awc",
                    samples = 123198009L,
                    trackIds = longArrayOf(
                        1151696896L, 1151705088L, 1151713280L, 1151721472L, 1151729664L,
                        1151737856L, 1151746048L, 1151754240L, 1151762432L, 1151770624L,
                        1151778816L, 1151787008L, 1151795200L, 1151803392L, 1151811584L,
                        1151819776L, 1151827968L, 1151836160L
                    ),
                    step = 8192L
                )
            )
        ),
        "RADIO_08_MEXICAN.rpf" to MixStation(
            file = "RADIO_08_MEXICAN.rpf",
            friendly = "East Los FM",
            parts = listOf(
                MixPart(
                    awcName = "mex_final_mix_32.awc",
                    samples = 118326227L,
                    trackIds = longArrayOf(
                        1150525440L, 1150533632L, 1150541824L, 1150550016L, 1150558208L,
                        1150566400L, 1150574592L, 1150582784L, 1150590976L, 1150599168L,
                        1150607360L, 1150615552L, 1150623744L, 1150631936L, 1150640128L
                    ),
                    step = 8192L
                )
            )
        ),
        "RADIO_14_DANCE_02.rpf" to MixStation(
            file = "RADIO_14_DANCE_02.rpf",
            friendly = "FlyLo FM",
            parts = listOf(
                MixPart(
                    awcName = "flylo_part1.awc",
                    samples = 125144304L,
                    trackIds = longArrayOf(
                        1151516672L, 1151524864L, 1151533056L, 1151541248L, 1151549440L,
                        1151557632L, 1151565824L, 1151574016L, 1151582208L, 1151590400L,
                        1151598592L, 1151606784L, 1151614976L, 1151623168L, 1151631360L,
                        1151639552L, 1151647744L, 1151655936L, 1151664128L, 1151672320L,
                        1151680512L, 1154031616L
                    ),
                    step = 8192L
                ),
                MixPart(
                    awcName = "flylo_part2.awc",
                    samples = 81173443L,
                    trackIds = longArrayOf(
                        1154039808L, 1154048000L, 1154056192L, 1154064384L, 1154318336L,
                        1154072576L, 1154080768L, 1154088960L, 1154097152L, 1154105344L,
                        1154113536L, 1154129920L
                    ),
                    step = 8192L
                )
            )
        )
    )

    val NG_STATIONS: Map<String, MixStation> = linkedMapOf(
        "RADIO_13_JAZZ.rpf" to MixStation(
            file = "RADIO_13_JAZZ.rpf",
            friendly = "WorldWide FM",
            isNg = true,
            parts = listOf(
                MixPart(
                    awcName = "wwfm_p1.awc",
                    samples = 70585211L,
                    trackIds = longArrayOf(
                        1151926272L, 1151934464L, 1151942656L, 1151950848L,
                        1151959040L, 1151967232L, 1151975424L, 1151983616L
                    ),
                    step = 8192L
                ),
                MixPart(
                    awcName = "wwfm_p2.awc",
                    samples = 65483106L,
                    trackIds = longArrayOf(
                        1151991808L, 1152000000L, 1152008192L, 1152016384L,
                        1152024576L, 1152032768L, 1152040960L, 1152049152L
                    ),
                    step = 8192L
                ),
                MixPart(
                    awcName = "wwfm_p3.awc",
                    samples = 94262266L,
                    trackIds = longArrayOf(
                        1152057344L, 1152065536L, 1152073728L, 1154146304L,
                        1154154496L, 1154162688L, 1154170880L, 1154179072L,
                        1154187264L, 1154195456L, 1154203648L
                    ),
                    step = 8192L
                ),
                MixPart(
                    awcName = "wwfm_p4.awc",
                    samples = 88637252L,
                    trackIds = longArrayOf(
                        1154203648L, 1154211840L, 1154220032L, 1154228224L,
                        1154236416L, 1154244608L, 1154252800L, 1154260992L,
                        1154269184L, 1154277376L, 1154285568L, 1154293760L
                    ),
                    step = 8192L
                )
            )
        )
    )

    val UNSUPPORTED: Map<String, UnsupportedStation> = linkedMapOf(
        "RADIO_05_TALK_01.rpf" to UnsupportedStation("RADIO_05_TALK_01.rpf", "West Coast Talk Radio", "talk"),
        "RADIO_11_TALK_02.rpf" to UnsupportedStation("RADIO_11_TALK_02.rpf", "Blaine County Radio", "talk"),
        "RADIO_ADVERTS.rpf" to UnsupportedStation("RADIO_ADVERTS.rpf", "Iklan Radio", "other"),
        "RADIO_NEWS.rpf" to UnsupportedStation("RADIO_NEWS.rpf", "Berita Radio", "other")
    )

    data class StationSummary(
        val file: String,
        val friendly: String,
        val kind: StationKind,
        val slotOrSegmentCount: Int,
        val partCount: Int,
        val slotNames: List<SongSlot>
    )

    fun allSummaries(): List<StationSummary> {
        val list = ArrayList<StationSummary>()
        DISCRETE_STATIONS.values.forEach { st ->
            list.add(
                StationSummary(
                    file = st.file,
                    friendly = st.friendly,
                    kind = StationKind.DISCRETE,
                    slotOrSegmentCount = st.slots.size,
                    partCount = 1,
                    slotNames = st.slots
                )
            )
        }
        MIX_STATIONS.values.forEach { st ->
            list.add(
                StationSummary(
                    file = st.file,
                    friendly = st.friendly,
                    kind = StationKind.MIX,
                    slotOrSegmentCount = st.parts.sumOf { it.trackIds.size },
                    partCount = st.parts.size,
                    slotNames = st.parts.map { SongSlot(it.awcName, it.samples) }
                )
            )
        }
        NG_STATIONS.values.forEach { st ->
            list.add(
                StationSummary(
                    file = st.file,
                    friendly = st.friendly,
                    kind = StationKind.NG_MIX,
                    slotOrSegmentCount = st.parts.sumOf { it.trackIds.size },
                    partCount = st.parts.size,
                    slotNames = st.parts.map { SongSlot(it.awcName, it.samples) }
                )
            )
        }
        UNSUPPORTED.values.forEach { st ->
            list.add(
                StationSummary(
                    file = st.file,
                    friendly = st.friendly,
                    kind = StationKind.UNSUPPORTED,
                    slotOrSegmentCount = 0,
                    partCount = 0,
                    slotNames = emptyList()
                )
            )
        }
        return list
    }
}
