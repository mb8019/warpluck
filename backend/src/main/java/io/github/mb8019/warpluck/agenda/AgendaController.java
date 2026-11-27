package io.github.mb8019.warpluck.agenda;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** "오늘 한눈에" 화면의 일정 모음 (받아 둔 목록에서 고른다) */
@RestController
public class AgendaController {

    private final AgendaService service;

    public AgendaController(AgendaService service) {
        this.service = service;
    }

    @GetMapping("/api/agenda")
    public Agenda agenda() {
        return service.agenda();
    }
}
