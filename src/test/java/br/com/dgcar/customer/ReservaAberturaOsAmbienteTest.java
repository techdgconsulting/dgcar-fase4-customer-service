package br.com.dgcar.customer;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class ReservaAberturaOsAmbienteTest {
 @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16-alpine");
 @Test void registraTransicoesEConsultaSobBloqueio()throws Exception{
  String schema="teste_"+UUID.randomUUID().toString().replace("-","");var admin=fonte(null);
  try(var c=admin.getConnection();var q=c.createStatement()){q.execute("CREATE SCHEMA "+schema);}
  try{var db=fonte(schema);Flyway.configure().dataSource(db).schemas(schema).defaultSchema(schema).load().migrate();var cadastro=new CustomerRepository(db);long cliente=cadastro.cadastrar("Cliente teste","cliente@example.invalid",UUID.randomUUID()),veiculo=cadastro.cadastrarVeiculo(cliente,"ABC1234");var reservas=new ReservaAberturaOsRepository(db);UUID chave=UUID.randomUUID(),os=UUID.randomUUID();
   assertEquals("Cliente teste",cadastro.buscarVeiculoPorId(veiculo).orElseThrow().clienteNome());assertEquals("Cliente teste",cadastro.listarVeiculos(cliente,0,100).get(0).clienteNome());assertEquals("Cliente teste",cadastro.atualizarVeiculo(veiculo,"Marca","Modelo",2024).orElseThrow().clienteNome());cadastro.atualizarCliente(cliente,"Nome atualizado",null,"cliente@example.invalid");assertEquals("Nome atualizado",cadastro.buscarVeiculoPorId(veiculo).orElseThrow().clienteNome());
   assertEquals(ReservaAberturaOsRepository.Estado.PENDENTE,reservas.reservar(chave,cliente,veiculo).estado());assertEquals(reservas.reservar(chave,cliente,veiculo),reservas.consultar(chave));
   var pendentes=reservas.listarPendentes(null);assertEquals(1,pendentes.reservas().size());assertEquals(chave,pendentes.reservas().get(0).requisicaoId());assertFalse(pendentes.haMais());assertTrue(reservas.listarPendentes(chave).reservas().isEmpty());
   try(var c=db.getConnection();var q=c.prepareStatement("UPDATE customer_clientes SET exclusao_em_curso=true WHERE id=?")){q.setLong(1,cliente);q.executeUpdate();}
   assertEquals(ReservaAberturaOsRepository.Estado.PENDENTE,reservas.reservar(chave,cliente,veiculo).estado());assertThrows(ReservaAberturaOsRepository.Inelegivel.class,()->reservas.reservar(UUID.randomUUID(),cliente,veiculo));
   assertEquals(ReservaAberturaOsRepository.Estado.CONFIRMADA,reservas.confirmar(chave,os).estado());assertEquals(os,reservas.confirmar(chave,os).osId());assertThrows(ReservaAberturaOsRepository.Conflito.class,()->reservas.confirmar(chave,UUID.randomUUID()));assertThrows(ReservaAberturaOsRepository.Conflito.class,()->reservas.cancelar(chave));
   assertTrue(reservas.listarPendentes(null).reservas().isEmpty());
   try(var c=db.getConnection();var q=c.prepareStatement("UPDATE customer_clientes SET exclusao_em_curso=false WHERE id=?")){q.setLong(1,cliente);q.executeUpdate();}
   UUID outraReserva=UUID.randomUUID();reservas.reservar(outraReserva,cliente,veiculo);assertThrows(ReservaAberturaOsRepository.Conflito.class,()->reservas.confirmar(outraReserva,os));assertEquals(ReservaAberturaOsRepository.Estado.PENDENTE,reservas.consultar(outraReserva).estado());
   UUID cancelada=UUID.randomUUID();reservas.reservar(cancelada,cliente,veiculo);assertEquals(ReservaAberturaOsRepository.Estado.CANCELADA,reservas.cancelar(cancelada).estado());assertEquals(ReservaAberturaOsRepository.Estado.CANCELADA,reservas.cancelar(cancelada).estado());assertThrows(ReservaAberturaOsRepository.Conflito.class,()->reservas.reservar(cancelada,cliente,veiculo));assertThrows(ReservaAberturaOsRepository.Conflito.class,()->reservas.confirmar(cancelada,UUID.randomUUID()));
   UUID cancelarVerificado=UUID.randomUUID();reservas.reservar(cancelarVerificado,cliente,veiculo);assertThrows(ReservaAberturaOsRepository.Conflito.class,()->reservas.cancelarSeCorresponde(cancelarVerificado,cliente,veiculo+1));assertEquals(ReservaAberturaOsRepository.Estado.PENDENTE,reservas.consultar(cancelarVerificado).estado());assertEquals(ReservaAberturaOsRepository.Estado.CANCELADA,reservas.cancelarSeCorresponde(cancelarVerificado,cliente,veiculo).estado());assertEquals(ReservaAberturaOsRepository.Estado.CANCELADA,reservas.cancelarSeCorresponde(cancelarVerificado,cliente,veiculo).estado());assertThrows(ReservaAberturaOsRepository.Conflito.class,()->reservas.cancelarSeCorresponde(chave,cliente,veiculo));
   UUID concorrente=UUID.randomUUID();var pool=java.util.concurrent.Executors.newFixedThreadPool(2);try{var inicio=new java.util.concurrent.CountDownLatch(1);java.util.concurrent.Callable<ReservaAberturaOsRepository.Reserva> tarefa=()->{inicio.await();return reservas.reservar(concorrente,cliente,veiculo);};var a=pool.submit(tarefa);var b=pool.submit(tarefa);inicio.countDown();assertEquals(a.get(),b.get());assertEquals(ReservaAberturaOsRepository.Estado.PENDENTE,reservas.consultar(concorrente).estado());}finally{pool.shutdownNow();}
   assertEquals(CustomerRepository.ExclusaoVeiculo.VINCULADO,cadastro.excluirVeiculo(veiculo,id->false));
   long semVinculo=cadastro.cadastrarVeiculo(cliente,"XYZ1234");assertEquals(CustomerRepository.ExclusaoVeiculo.VINCULADO,cadastro.excluirVeiculo(semVinculo,id->true));assertThrows(java.io.IOException.class,()->cadastro.excluirVeiculo(semVinculo,id->{throw new java.io.IOException();}));assertTrue(cadastro.buscarVeiculoPorId(semVinculo).isPresent());
   UUID canceladaSemOs=UUID.randomUUID();reservas.reservar(canceladaSemOs,cliente,semVinculo);reservas.cancelar(canceladaSemOs);assertEquals(CustomerRepository.ExclusaoVeiculo.EXCLUIDO,cadastro.excluirVeiculo(semVinculo,id->false));assertEquals(CustomerRepository.ExclusaoVeiculo.INEXISTENTE,cadastro.excluirVeiculo(semVinculo,id->false));assertEquals(semVinculo,reservas.consultar(canceladaSemOs).veiculoId());assertThrows(ReservaAberturaOsRepository.Conflito.class,()->reservas.reservar(canceladaSemOs,cliente,semVinculo));
   long corrida=cadastro.cadastrarVeiculo(cliente,"DEF1234");UUID chaveCorrida=UUID.randomUUID();var concorrencia=java.util.concurrent.Executors.newFixedThreadPool(2);try{var inicio=new java.util.concurrent.CountDownLatch(1);var abrir=concorrencia.submit(()->{inicio.await();try{reservas.reservar(chaveCorrida,cliente,corrida);return true;}catch(ReservaAberturaOsRepository.Inelegivel ex){return false;}});var excluir=concorrencia.submit(()->{inicio.await();return cadastro.excluirVeiculo(corrida,id->false);});inicio.countDown();boolean reservou=abrir.get();var excluiu=excluir.get();assertEquals(reservou?CustomerRepository.ExclusaoVeiculo.VINCULADO:CustomerRepository.ExclusaoVeiculo.EXCLUIDO,excluiu);}finally{concorrencia.shutdownNow();}
   var semOs=new CustomerRepository.VinculoOsVeiculo(){public boolean possuiOrdens(long id){return false;}public boolean possuiOrdensCliente(long id){return false;}};
   assertEquals(CustomerRepository.ExclusaoVeiculo.VINCULADO,cadastro.excluirCliente(cliente,semOs,UUID.randomUUID()));
   long semVeiculo=cadastro.cadastrar("Sem veiculo","semveiculo@example.invalid",UUID.randomUUID());
   var comOs=new CustomerRepository.VinculoOsVeiculo(){public boolean possuiOrdens(long id){return false;}public boolean possuiOrdensCliente(long id){return true;}};
   assertEquals(CustomerRepository.ExclusaoVeiculo.VINCULADO,cadastro.excluirCliente(semVeiculo,comOs,UUID.randomUUID()));
   assertThrows(java.io.IOException.class,()->cadastro.excluirCliente(semVeiculo,id->false,UUID.randomUUID()));assertTrue(cadastro.buscarPorId(semVeiculo).isPresent());
   assertEquals(CustomerRepository.ExclusaoVeiculo.EXCLUIDO,cadastro.excluirCliente(semVeiculo,semOs,UUID.randomUUID()));assertTrue(cadastro.buscarPorId(semVeiculo).isEmpty());
   assertEquals(CustomerRepository.ExclusaoVeiculo.INEXISTENTE,cadastro.excluirCliente(semVeiculo,semOs,UUID.randomUUID()));
   try(var c=db.getConnection();var q=c.prepareStatement("SELECT status,versao FROM customer_outbox WHERE cliente_id=? ORDER BY versao DESC LIMIT 1")){q.setLong(1,semVeiculo);try(var r=q.executeQuery()){assertTrue(r.next());assertEquals("EXCLUIDO",r.getString(1));assertEquals(2,r.getLong(2));}}
   long removivel=cadastro.cadastrar("Cliente removivel","removivel@example.invalid",UUID.randomUUID()),carroRemovivel=cadastro.cadastrarVeiculo(removivel,"GHI1234");UUID reservaCancelada=UUID.randomUUID();reservas.reservar(reservaCancelada,removivel,carroRemovivel);reservas.cancelar(reservaCancelada);assertEquals(CustomerRepository.ExclusaoVeiculo.EXCLUIDO,cadastro.excluirVeiculo(carroRemovivel,id->false));assertEquals(CustomerRepository.ExclusaoVeiculo.EXCLUIDO,cadastro.excluirCliente(removivel,semOs,UUID.randomUUID()));assertEquals(removivel,reservas.consultar(reservaCancelada).clienteId());
   long clienteCorrida=cadastro.cadastrar("Cliente concorrente","concorrente@example.invalid",UUID.randomUUID());var disputaCliente=java.util.concurrent.Executors.newFixedThreadPool(2);try{
    var inicio=new java.util.concurrent.CountDownLatch(1);
    var criar=disputaCliente.submit(()->{inicio.await();try{cadastro.cadastrarVeiculo(clienteCorrida,"JKL1234");return true;}catch(java.sql.SQLException ex){if("23503".equals(ex.getSQLState()))return false;throw ex;}});
    var excluir=disputaCliente.submit(()->{inicio.await();return cadastro.excluirCliente(clienteCorrida,semOs,UUID.randomUUID());});
    inicio.countDown();boolean criou=criar.get();assertEquals(criou?CustomerRepository.ExclusaoVeiculo.VINCULADO:CustomerRepository.ExclusaoVeiculo.EXCLUIDO,excluir.get());
   }finally{disputaCliente.shutdownNow();}
  }finally{try(var c=admin.getConnection();var q=c.createStatement()){q.execute("DROP SCHEMA "+schema+" CASCADE");}}
 }
 private static PGSimpleDataSource fonte(String schema){var d=new PGSimpleDataSource();d.setURL(postgres.getJdbcUrl());d.setCurrentSchema(schema==null?"public":schema);d.setUser(postgres.getUsername());d.setPassword(postgres.getPassword());return d;}
}
