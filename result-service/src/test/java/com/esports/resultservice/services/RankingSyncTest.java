package com.esports.resultservice.services;

import com.esports.resultservice.clients.*;
import com.esports.resultservice.models.RankingPendiente;
import com.esports.resultservice.models.dtos.PartidaDTO;
import com.esports.resultservice.repositories.RankingPendienteRepository;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class RankingSyncTest {
    RankingPendienteRepository repo;
    RankingClient rankings;
    PartidaClient partidas;
    RankingSync sync;
    AtomicBoolean conexionRetenida;
    RankingPendiente job;

    @BeforeEach void setup() {
        repo=mock(RankingPendienteRepository.class);
        rankings=mock(RankingClient.class);
        partidas=mock(PartidaClient.class);
        var manager=mock(PlatformTransactionManager.class);
        conexionRetenida=new AtomicBoolean();
        when(manager.getTransaction(any())).thenAnswer(i -> {
            assertThat(conexionRetenida.getAndSet(true)).isFalse();
            return new SimpleTransactionStatus();
        });
        doAnswer(i -> { conexionRetenida.set(false); return null; }).when(manager).commit(any());
        sync=new RankingSync(repo,rankings,partidas,manager);
        job=new RankingPendiente(10L);
    }

    @Test void liberaLaTransaccionAntesDeLlamarServiciosRemotos() {
        when(repo.findById(job.getId())).thenAnswer(i -> {
            assertThat(conexionRetenida).isTrue();
            return Optional.of(job);
        });
        var partida=new PartidaDTO(); partida.setTorneoId(3L);
        when(partidas.getPartidaById(10L)).thenAnswer(i -> {
            assertThat(conexionRetenida).isFalse();
            return partida;
        });
        doAnswer(i -> { assertThat(conexionRetenida).isFalse(); return null; }).when(rankings).recalcular(3L);
        sync.process(job.getId());
        verify(rankings).recalcular(3L);
        verify(repo).deleteById(job.getId());
    }

    @Test void conservaLaTareaSiElServicioRemotoFalla() {
        when(repo.findById(job.getId())).thenReturn(Optional.of(job));
        when(partidas.getPartidaById(10L)).thenThrow(new IllegalStateException("Sin red"));
        sync.process(job.getId());
        verify(repo,never()).deleteById(anyString());
    }

    @Test void encolarNoHaceHttpDentroDeLaTransaccionDelResultado() {
        sync.enqueue(10L);
        verify(repo).save(any(RankingPendiente.class));
        verifyNoInteractions(partidas,rankings);
    }
}
