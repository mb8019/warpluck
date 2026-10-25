package io.github.mb8019.warpluck.api;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 같이 불러와 저장한 게임들의 작업 id (게임마다 하나) */
public record LinkRequest(@NotNull @Size(min = 2, max = 4) List<@NotBlank @Size(max = 64) String> ids) {
}
