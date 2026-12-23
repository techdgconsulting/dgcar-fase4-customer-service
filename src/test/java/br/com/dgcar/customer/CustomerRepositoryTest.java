package br.com.dgcar.customer;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;
@Testcontainers class CustomerRepositoryTest {
 @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16-alpine");
 @Test void cadastroHttpPreservaEnderecoInformadoSemConsultarViaCep()throws Exception{
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());Flyway.configure().dataSource(db).load().migrate();var repo=new CustomerRepository(db);
  var gerador=java.security.KeyPairGenerator.getInstance("RSA");gerador.initialize(2048);var par=gerador.generateKeyPair();var agora=java.time.Instant.now();
  var claims=new com.nimbusds.jwt.JWTClaimsSet.Builder().issuer("identity").audience("customer").subject(UUID.randomUUID().toString()).claim("perfil","GESTOR").issueTime(java.util.Date.from(agora)).notBeforeTime(java.util.Date.from(agora)).expirationTime(java.util.Date.from(agora.plusSeconds(300))).jwtID(UUID.randomUUID().toString()).build();
  var jwt=new com.nimbusds.jwt.SignedJWT(new com.nimbusds.jose.JWSHeader.Builder(com.nimbusds.jose.JWSAlgorithm.RS256).type(new com.nimbusds.jose.JOSEObjectType("at+jwt")).keyID("chave-1").build(),claims);jwt.sign(new com.nimbusds.jose.crypto.RSASSASigner(par.getPrivate()));
  var auth=new br.com.dgcar.customer.security.AutorizadorLocal((java.security.interfaces.RSAPublicKey)par.getPublic(),"identity","customer","chave-1",java.time.Clock.systemUTC());var consultas=new java.util.concurrent.atomic.AtomicInteger();
  try(var api=ApiLocalCustomer.iniciar(repo,0,auth,null,"127.0.0.1",cep->{consultas.incrementAndGet();return java.util.Optional.empty();})){
   var corpo="{\"documento\":\"12345678909\",\"nome\":\"Cliente Manual\",\"email\":\"manual@example.invalid\",\"cep\":\"01310100\",\"logradouro\":\"Rua informada\",\"cidade\":\"Cidade\",\"uf\":\"sp\"}";
   var req=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+api.porta()+"/v1/clientes")).header("Authorization","Bearer "+jwt.serialize()).header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString(corpo)).build();
   var resp=java.net.http.HttpClient.newHttpClient().send(req,java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(201,resp.statusCode());assertEquals(0,consultas.get());long id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp.body()).path("id").longValue();var salvo=repo.buscarPorId(id).orElseThrow();assertEquals("Rua informada",salvo.logradouro());assertEquals("Cidade",salvo.cidade());assertEquals("01310100",salvo.cep());assertEquals("sp",salvo.uf());
  }
 }
 @Test void consultaVeiculoPorPlacaNormalizada()throws Exception{
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());Flyway.configure().dataSource(db).load().migrate();
  var repo=new CustomerRepository(db);long cliente=repo.cadastrar("Consulta placa","consulta-placa@exemplo.com",UUID.randomUUID());long id=repo.cadastrarVeiculoCompleto(cliente,"XYZ-1A23","Marca","Modelo",2020);
  var encontrado=repo.buscarVeiculoPorPlaca("xyz1a23").orElseThrow();assertEquals(id,encontrado.id());assertEquals(cliente,encontrado.clienteId());assertEquals(id,repo.buscarVeiculoPorPlaca("XYZ-1A23").orElseThrow().id());assertTrue(repo.buscarVeiculoPorPlaca("XYZ1A24").isEmpty());assertThrows(IllegalArgumentException.class,()->repo.buscarVeiculoPorPlaca("invalida"));
 }
 @Test void cadastroStatusHistoricoERepublicacao()throws Exception{
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());Flyway.configure().dataSource(db).load().migrate();
  var repo=new CustomerRepository(db);var correlation=UUID.randomUUID();long cliente=repo.cadastrar("Cliente","cliente@exemplo.com",correlation);long veiculo=repo.cadastrarVeiculo(cliente,"abc1234");assertTrue(veiculo>0);
  assertTrue(repo.alterarStatus(cliente,CustomerRepository.Status.INATIVO,correlation));assertFalse(repo.alterarStatus(cliente,CustomerRepository.Status.INATIVO,correlation));repo.republicarStatus(cliente,correlation);
  try(var c=db.getConnection();var p=c.prepareStatement("SELECT (SELECT count(*) FROM customer_outbox WHERE cliente_id=?), (SELECT count(*) FROM customer_status_historico WHERE cliente_id=?), (SELECT versao FROM customer_clientes WHERE id=?), (SELECT placa FROM customer_veiculos WHERE id=?)")){p.setLong(1,cliente);p.setLong(2,cliente);p.setLong(3,cliente);p.setLong(4,veiculo);try(var r=p.executeQuery()){assertTrue(r.next());assertEquals(3,r.getInt(1));assertEquals(2,r.getInt(2));assertEquals(2,r.getLong(3));assertEquals("ABC1234",r.getString(4));}}
  assertThrows(IllegalArgumentException.class,()->repo.alterarStatus(999999,CustomerRepository.Status.ATIVO,correlation));
 }
 @Test void cadastroEAtualizacaoDeEmailPreservamStatusEEventos()throws Exception{
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());Flyway.configure().dataSource(db).load().migrate();
  var repo=new CustomerRepository(db);var correlation=UUID.randomUUID();long cliente=repo.cadastrar("Cliente Contato","  pessoa@exemplo.com  ",correlation);
  var contato=repo.consultarContato(cliente).orElseThrow();assertEquals(cliente,contato.clienteId());assertEquals("Cliente Contato",contato.nome());assertEquals("pessoa@exemplo.com",contato.email());assertEquals(CustomerRepository.Status.ATIVO,contato.status());
  assertTrue(repo.atualizarEmail(cliente,"novo@exemplo.com"));assertEquals("novo@exemplo.com",repo.consultarContato(cliente).orElseThrow().email());
  assertThrows(IllegalArgumentException.class,()->repo.atualizarEmail(cliente," "));
  assertThrows(IllegalArgumentException.class,()->repo.atualizarEmail(cliente,null));assertThrows(IllegalArgumentException.class,()->repo.cadastrar("Sem e-mail",correlation));assertFalse(repo.atualizarEmail(999999,"outro@exemplo.com"));assertTrue(repo.consultarContato(999999).isEmpty());
  for(String email:java.util.List.of("sem-arroba","@exemplo.com","pessoa@","a@@b","a@b\ninjetado","x".repeat(99)+"@b"))assertThrows(IllegalArgumentException.class,()->repo.atualizarEmail(cliente,email));
  assertThrows(IllegalArgumentException.class,()->repo.consultarContato(0));assertThrows(IllegalArgumentException.class,()->repo.atualizarEmail(0,"a@b"));
  repo.alterarStatus(cliente,CustomerRepository.Status.INATIVO,correlation);assertEquals(CustomerRepository.Status.INATIVO,repo.consultarContato(cliente).orElseThrow().status());
  try(var c=db.getConnection();var p=c.prepareStatement("SELECT versao,(SELECT count(*) FROM customer_outbox WHERE cliente_id=?),(SELECT count(*) FROM customer_status_historico WHERE cliente_id=?) FROM customer_clientes WHERE id=?")){p.setLong(1,cliente);p.setLong(2,cliente);p.setLong(3,cliente);try(var r=p.executeQuery()){assertTrue(r.next());assertEquals(2,r.getLong(1));assertEquals(2,r.getInt(2));assertEquals(2,r.getInt(3));}}
 }
 @Test void migracaoPreservaClientesAnterioresSemEmail()throws Exception{
  var raiz=new PGSimpleDataSource();raiz.setURL(postgres.getJdbcUrl());raiz.setUser(postgres.getUsername());raiz.setPassword(postgres.getPassword());
  try(var c=raiz.getConnection();var s=c.createStatement()){s.execute("CREATE SCHEMA migracao_contato");}
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setCurrentSchema("migracao_contato");db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());
  Flyway.configure().dataSource(db).schemas("migracao_contato").defaultSchema("migracao_contato").target("1").load().migrate();
  try(var c=db.getConnection();var s=c.createStatement()){s.execute("INSERT INTO customer_clientes(nome,status,versao) VALUES ('Cliente antigo','ATIVO',1)");}
  Flyway.configure().dataSource(db).schemas("migracao_contato").defaultSchema("migracao_contato").target("2").load().migrate();
  assertThrows(org.flywaydb.core.api.FlywayException.class,()->Flyway.configure().dataSource(db).schemas("migracao_contato").defaultSchema("migracao_contato").load().migrate());
  try(var c=db.getConnection();var s=c.createStatement()){s.execute("UPDATE customer_clientes SET email='antigo@exemplo.com'");}
  Flyway.configure().dataSource(db).schemas("migracao_contato").defaultSchema("migracao_contato").load().migrate();
  try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT nome,status,email FROM customer_clientes")){assertTrue(r.next());assertEquals("Cliente antigo",r.getString(1));assertEquals("ATIVO",r.getString(2));assertEquals("antigo@exemplo.com",r.getString(3));assertFalse(r.next());}
 }
 @Test void migracaoVeiculosRejeitaColisoesSemAlterarRegistros()throws Exception{
  var raiz=new PGSimpleDataSource();raiz.setURL(postgres.getJdbcUrl());raiz.setUser(postgres.getUsername());raiz.setPassword(postgres.getPassword());
  try(var c=raiz.getConnection();var s=c.createStatement()){s.execute("CREATE SCHEMA migracao_veiculo");}
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setCurrentSchema("migracao_veiculo");db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());
  Flyway.configure().dataSource(db).schemas("migracao_veiculo").defaultSchema("migracao_veiculo").target("4").load().migrate();
  try(var c=db.getConnection();var s=c.createStatement()){
   s.execute("INSERT INTO customer_clientes(nome,email,status,versao) VALUES ('Cliente','pessoa@exemplo.com','ATIVO',1)");
   s.execute("INSERT INTO customer_veiculos(cliente_id,placa) VALUES (1,'ABC1234'),(1,'ABC-1234')");
  }
  assertThrows(org.flywaydb.core.api.FlywayException.class,()->Flyway.configure().dataSource(db).schemas("migracao_veiculo").defaultSchema("migracao_veiculo").load().migrate());
  try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT count(*) FROM customer_veiculos")){assertTrue(r.next());assertEquals(2,r.getInt(1));}
 }
 @Test void concorrenciaDeDocumentosPreservaUnicidadeESemSobrescrita()throws Exception{
  var raiz=new PGSimpleDataSource();raiz.setURL(postgres.getJdbcUrl());raiz.setUser(postgres.getUsername());raiz.setPassword(postgres.getPassword());
  try(var c=raiz.getConnection();var s=c.createStatement()){s.execute("CREATE SCHEMA concorrencia_documento");}
  var db=new PGSimpleDataSource();db.setURL(postgres.getJdbcUrl());db.setCurrentSchema("concorrencia_documento");db.setUser(postgres.getUsername());db.setPassword(postgres.getPassword());
  Flyway.configure().dataSource(db).schemas("concorrencia_documento").defaultSchema("concorrencia_documento").load().migrate();
  var repo=new CustomerRepository(db);long primeiro=repo.cadastrar("Primeiro","primeiro@exemplo.com",UUID.randomUUID());
  long segundo=repo.cadastrar("Segundo","segundo@exemplo.com",UUID.randomUUID());
  long terceiro=repo.cadastrar("Terceiro","terceiro@exemplo.com",UUID.randomUUID());
  var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
  try{
   var inicio=new java.util.concurrent.CountDownLatch(1);
   java.util.concurrent.Callable<String> a=()->associarApos(inicio,repo,primeiro,"52998224725");
   java.util.concurrent.Callable<String> b=()->associarApos(inicio,repo,segundo,"52998224725");
   var fa=executor.submit(a);var fb=executor.submit(b);inicio.countDown();
   assertEquals(java.util.Set.of("ASSOCIADO","23505"),java.util.Set.of(fa.get(15,java.util.concurrent.TimeUnit.SECONDS),fb.get(15,java.util.concurrent.TimeUnit.SECONDS)));
   assertTrue(repo.buscarPorDocumento("52998224725").isPresent());
   var inicioMesmoCliente=new java.util.concurrent.CountDownLatch(1);
   var fc=executor.submit(()->associarApos(inicioMesmoCliente,repo,terceiro,"11222333000181"));
   var fd=executor.submit(()->associarApos(inicioMesmoCliente,repo,terceiro,"11144477735"));
   inicioMesmoCliente.countDown();
   assertEquals(java.util.Set.of("ASSOCIADO","CONFLITO"),java.util.Set.of(fc.get(15,java.util.concurrent.TimeUnit.SECONDS),fd.get(15,java.util.concurrent.TimeUnit.SECONDS)));
   String salvo=repo.buscarPorId(terceiro).orElseThrow().documento();assertTrue(java.util.Set.of("11222333000181","11144477735").contains(salvo));
  }finally{executor.shutdownNow();}
 }
 private static String associarApos(java.util.concurrent.CountDownLatch inicio,CustomerRepository repo,long id,String documento)throws Exception{
  if(!inicio.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Início não liberado");
  try{return repo.associarDocumento(id,documento).name();}catch(java.sql.SQLException e){if("23505".equals(e.getSQLState()))return e.getSQLState();throw e;}
 }
}
