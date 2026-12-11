use serde::Serialize;

use crate::state::{
    adjust_bond_score, get_bond_score, get_discovered_tablet_count, get_discovered_tablets,
    has_witnessed_watchman_hesitation, is_relay_tablet_discovered, is_watchman_killed_before_truth,
    is_watchman_unlocked_via_tethers, knows_ninth_planet_truth, try_discover_relay_tablet,
    try_discover_tablet,
};

pub const TABLET_COUNT: usize = 6;

#[derive(Debug, Clone, Copy)]
pub struct BasaltTablet {
    pub id: u8,
    pub title: &'static str,
    pub location_label: &'static str,
    pub body: &'static str,
}

#[derive(Debug, Clone, Serialize)]
pub struct DiscoveredTabletView {
    pub id: u8,
    pub title: &'static str,
    pub location_label: &'static str,
    pub body: &'static str,
    pub seeker_note: &'static str,
    pub discovered: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct TabletReadOutcome {
    pub valid: bool,
    pub newly_discovered: bool,
    pub tablet_id: u8,
    pub discovered_count: usize,
    pub truth_awakened: bool,
    pub remorse_triggered: bool,
    pub title: String,
    pub location_label: String,
    pub body: String,
    pub seeker_note: String,
    pub subtitle: String,
    pub bond_score: i32,
}

pub static PRE_RECORD_TABLET: BasaltTablet = BasaltTablet {
    id: 0,
    title: "⟦secretfire.tablet.t001⟧",
    location_label: "⟦secretfire.tablet.t002⟧",
    body: "⟦secretfire.tablet.t003⟧",
};

pub static TABLETS: [BasaltTablet; TABLET_COUNT] = [
    BasaltTablet {
        id: 1,
        title: "⟦secretfire.tablet.t004⟧",
        location_label: "⟦secretfire.tablet.t005⟧",
        body: "⟦secretfire.tablet.t006⟧",
    },
    BasaltTablet {
        id: 2,
        title: "⟦secretfire.tablet.t007⟧",
        location_label: "⟦secretfire.tablet.t005⟧",
        body: "⟦secretfire.tablet.t008⟧",
    },
    BasaltTablet {
        id: 3,
        title: "⟦secretfire.tablet.t009⟧",
        location_label: "⟦secretfire.tablet.t010⟧",
        body: "⟦secretfire.tablet.t011⟧",
    },
    BasaltTablet {
        id: 4,
        title: "⟦secretfire.tablet.t012⟧",
        location_label: "⟦secretfire.tablet.t013⟧",
        body: "⟦secretfire.tablet.t014⟧",
    },
    BasaltTablet {
        id: 5,
        title: "⟦secretfire.tablet.t015⟧",
        location_label: "⟦secretfire.tablet.t013⟧",
        body: "⟦secretfire.tablet.t016⟧",
    },
    BasaltTablet {
        id: 6,
        title: "⟦secretfire.tablet.t017⟧",
        location_label: "⟦secretfire.tablet.t018⟧",
        body: "⟦secretfire.tablet.t019⟧",
    },
];

pub fn tablet_seeker_note(id: u8) -> &'static str {
    match id {
        0 => "⟦secretfire.tablet.t020⟧",
        1 => "⟦secretfire.tablet.t021⟧",
        2 => "⟦secretfire.tablet.t022⟧",
        3 => "⟦secretfire.tablet.t023⟧",
        4 => "⟦secretfire.tablet.t024⟧",
        5 => "⟦secretfire.tablet.t025⟧",
        6 => "⟦secretfire.tablet.t026⟧",
        _ => "",
    }
}

pub fn tablet_by_id(id: u8) -> Option<&'static BasaltTablet> {
    if id == 0 {
        return Some(&PRE_RECORD_TABLET);
    }
    TABLETS.iter().find(|t| t.id == id)
}

pub fn read_tablet(id: u8, player_uuid: &str) -> TabletReadOutcome {
    if id == 0 {
        let newly_discovered = try_discover_relay_tablet();
        let bond = if newly_discovered && !player_uuid.trim().is_empty() {
            adjust_bond_score(player_uuid, 6)
        } else {
            get_bond_score(player_uuid)
        };
        return TabletReadOutcome {
            valid: true,
            newly_discovered,
            tablet_id: PRE_RECORD_TABLET.id,
            discovered_count: get_discovered_tablet_count(),
            truth_awakened: false,
            remorse_triggered: false,
            title: PRE_RECORD_TABLET.title.to_string(),
            location_label: PRE_RECORD_TABLET.location_label.to_string(),
            body: PRE_RECORD_TABLET.body.to_string(),
            seeker_note: tablet_seeker_note(PRE_RECORD_TABLET.id).to_string(),
            subtitle: PRE_RECORD_TABLET.body.to_string(),
            bond_score: bond,
        };
    }

    let Some(tablet) = tablet_by_id(id) else {
        return TabletReadOutcome {
            valid: false,
            newly_discovered: false,
            tablet_id: id,
            discovered_count: get_discovered_tablet_count(),
            truth_awakened: knows_ninth_planet_truth(),
            remorse_triggered: false,
            title: String::new(),
            location_label: String::new(),
            body: String::new(),
            seeker_note: String::new(),
            subtitle: String::new(),
            bond_score: get_bond_score(player_uuid),
        };
    };

    let newly_discovered = try_discover_tablet(id);
    let total = get_discovered_tablet_count();
    let truth_awakened = newly_discovered && total == 3 && !is_watchman_killed_before_truth();
    let remorse_triggered = newly_discovered && is_watchman_killed_before_truth();

    let bond = if newly_discovered && !player_uuid.trim().is_empty() {
        adjust_bond_score(player_uuid, 8)
    } else {
        get_bond_score(player_uuid)
    };

    // Never spoil the Watchman twist on Tablet #3 with an explicit confession:
    // emit the tablet inscription itself (or quiet remorse after premature defeat).
    let subtitle = if remorse_triggered {
        format!(
            "⟦secretfire.tablet.truth¦{}¦{}¦{}⟧",
            total, TABLET_COUNT, tablet.title
        )
    } else if newly_discovered {
        format!(
            "{} ({}/{}) - {}",
            tablet.title, total, TABLET_COUNT, tablet.body
        )
    } else {
        format!(
            "{} - {}",
            tablet.title, tablet.body
        )
    };

    TabletReadOutcome {
        valid: true,
        newly_discovered,
        tablet_id: tablet.id,
        discovered_count: total,
        truth_awakened,
        remorse_triggered,
        title: tablet.title.to_string(),
        location_label: tablet.location_label.to_string(),
        body: tablet.body.to_string(),
        seeker_note: tablet_seeker_note(tablet.id).to_string(),
        subtitle,
        bond_score: bond,
    }
}

pub fn discovered_tablets_json() -> String {
    let discovered = get_discovered_tablets();
    let pre_open = is_relay_tablet_discovered();
    let mut views = Vec::with_capacity(TABLET_COUNT + 1);
    views.push(DiscoveredTabletView {
        id: PRE_RECORD_TABLET.id,
        title: if pre_open {
            PRE_RECORD_TABLET.title
        } else {
            "⟦secretfire.tablet.t027⟧"
        },
        location_label: PRE_RECORD_TABLET.location_label,
        body: if pre_open {
            PRE_RECORD_TABLET.body
        } else {
            "⟦secretfire.tablet.t028⟧"
        },
        seeker_note: if pre_open {
            tablet_seeker_note(PRE_RECORD_TABLET.id)
        } else {
            ""
        },
        discovered: pre_open,
    });
    views.extend(TABLETS.iter().map(|tablet| {
        let is_open = discovered.contains(&tablet.id);
        DiscoveredTabletView {
            id: tablet.id,
            title: if is_open {
                tablet.title
            } else {
                "⟦secretfire.tablet.t029⟧"
            },
            location_label: if is_open {
                tablet.location_label
            } else {
                "⟦secretfire.tablet.t030⟧"
            },
            body: if is_open {
                tablet.body
            } else {
                "⟦secretfire.tablet.t031⟧"
            },
            seeker_note: if is_open {
                tablet_seeker_note(tablet.id)
            } else {
                ""
            },
            discovered: is_open,
        }
    }));
    serde_json::to_string(&views).unwrap_or_else(|_| "[]".to_string())
}

pub fn watchman_final_whisper() -> &'static str {
    if is_watchman_unlocked_via_tethers() {
        "⟦secretfire.tablet.t032⟧"
    } else if has_witnessed_watchman_hesitation() {
        "⟦secretfire.tablet.t033⟧"
    } else if !is_watchman_killed_before_truth() && knows_ninth_planet_truth() {
        "⟦secretfire.tablet.t032⟧"
    } else {
        "⟦secretfire.tablet.t034⟧"
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::state::{
        clear_discovered_tablets, clear_memory_registries, is_watchman_killed_before_truth,
        set_watchman_defeated, set_watchman_unlocked_via_tethers,
        set_witnessed_watchman_hesitation,
    };

    #[test]
    fn tablets_have_no_forbidden_cliches_or_paper_references() {
        let _state_guard = crate::state::test_state_lock();
        let forbidden = [
            "Vaelor",
            "Nexus",
            "Aether",
            "Kül Tiranı",
            "Boşluk Lordu",
            "Kadim İmparatorluk",
            "kağıt",
            "kâğıt",
            "parşömen",
        ];
        for tablet in std::iter::once(&PRE_RECORD_TABLET).chain(TABLETS.iter()) {
            for word in &forbidden {
                assert!(
                    !tablet.title.contains(word) && !tablet.body.contains(word),
                    "Tablet {} contains forbidden word '{}'",
                    tablet.id,
                    word
                );
            }
        }
    }

    #[test]
    fn truth_threshold_and_final_whisper_branch_cleanly() {
        let _state_guard = crate::state::test_state_lock();
        let _guard = crate::state::test_memory_lock();
        clear_memory_registries();
        clear_discovered_tablets();

        let uuid = "tablet-test-uuid";
        let o0 = read_tablet(0, uuid);
        assert!(o0.valid && o0.newly_discovered && !o0.truth_awakened);
        assert_eq!(o0.discovered_count, 0, "Pre-record tablet 0 must not count toward Dead Earth tablets");

        let o1 = read_tablet(1, uuid);
        assert!(o1.valid && o1.newly_discovered && !o1.truth_awakened);
        assert_eq!(o1.discovered_count, 1);

        let repeat = read_tablet(1, uuid);
        assert!(repeat.valid && !repeat.newly_discovered);
        assert_eq!(repeat.discovered_count, 1);

        let _ = read_tablet(2, uuid);
        let o3 = read_tablet(3, uuid);
        assert!(o3.truth_awakened);
        assert!(
            crate::test_l10n::tr(&o3.subtitle).contains("İlk zırhı") || crate::test_l10n::tr(&o3.subtitle).contains("Eklemler"),
            "Tablet 3 must present carved basalt record without spoiling the twist explicitly, got: {}",
            o3.subtitle
        );
        assert!(!crate::test_l10n::tr(&o3.subtitle).contains("hatırladı"));
        assert!(!crate::test_l10n::tr(&o3.subtitle).contains("O nabız yabancı değilmiş"));
        assert!(!o3.seeker_note.is_empty());

        // Truth learned before Watchman defeat -> peaceful handover whisper
        set_watchman_defeated(true);
        assert!(!is_watchman_killed_before_truth());
        assert_eq!(
            crate::test_l10n::tr(watchman_final_whisper()),
            "Çağrımız ulaşmış. Geç kalmadın. Ocak senin."
        );

        // Hesitation scene witnessed -> special closing remorse whisper
        set_witnessed_watchman_hesitation(true);
        assert_eq!(
            crate::test_l10n::tr(watchman_final_whisper()),
            "Silahsız gelmiştin. Elimi durduramadım. Bağışla."
        );

        // Energy tethers severed after hesitation -> peaceful handover whisper!
        set_watchman_unlocked_via_tethers(true);
        assert_eq!(
            crate::test_l10n::tr(watchman_final_whisper()),
            "Çağrımız ulaşmış. Geç kalmadın. Ocak senin."
        );

        // Killed before truth -> remorse whisper & later tablet read triggers remorse
        clear_memory_registries();
        set_watchman_defeated(true);
        assert!(is_watchman_killed_before_truth());
        assert_eq!(
            crate::test_l10n::tr(watchman_final_whisper()),
            "Sonunda geldiniz. Neden kılıçla?"
        );
        let late = read_tablet(6, uuid);
        assert!(late.remorse_triggered);
        assert!(crate::test_l10n::tr(&late.subtitle).contains("bekliyormuş"));

        clear_memory_registries();
    }
}
