package io.github.mb8019.warpluck.agenda;

import java.util.Arrays;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** "오늘 한눈에" 화면의 일정 모음 (받아 둔 목록에서 고른다) */
@RestController
public class AgendaController {

    /**
     * 화면이 아는 게임을 알려 주지 않았을 때(2026-12-14 전에 받은 화면) 주는 게임. 그 화면은 모르는 게임의 일정을 받으면
     * 그리다가 멈춘다: 새 게임(실버 팰리스부터)은 화면이 안다고 알려 줄 때만 준다. 여기에는 게임을 더하지 않는다
     */
    static final Set<String> BEFORE_GAMES_PARAM = Set.of("genshin", "starrail", "zzz", "wuwa", "bluearchive", "ggst", "limbus", "eternalreturn",
            "maplestory");
    private static final Pattern GAME = Pattern.compile("[a-z]{2,20}");
    /** 이보다 뒤의 칸은 읽지 않는다 */
    private static final int MAX_GAMES = 40;

    private final AgendaService service;

    public AgendaController(AgendaService service) {
        this.service = service;
    }

    /**
     * @param games 화면이 아는 게임 (쉼표로 이은 이름). 그 게임의 일정만 준다. 없으면 예전 화면이 알던 게임만
     */
    @GetMapping("/api/agenda")
    public Agenda agenda(@RequestParam(name = "games", required = false) String games) {
        return service.agenda(known(games));
    }

    /** 게임 이름 모양이 아닌 칸은 버린다. 값이 없거나 비어 있으면 예전 화면이 알던 게임 */
    static Set<String> known(String games) {
        if (games == null || games.isBlank()) {
            return BEFORE_GAMES_PARAM;
        }
        return Arrays.stream(games.split(",", MAX_GAMES + 1)).limit(MAX_GAMES).map(String::strip).filter(game -> GAME.matcher(game).matches())
                .collect(Collectors.toUnmodifiableSet());
    }
}
