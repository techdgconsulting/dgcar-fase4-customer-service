package br.com.dgcar.customer;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;

public final class CustomerRepository {
 public enum Status { ATIVO, INATIVO }
 public record Contato(long clienteId,String nome,String email,Status status) {}
 public record Cliente(long id,@com.fasterxml.jackson.databind.annotation.JsonSerialize(using=DocumentoFormatadoSerializer.class) String documento,String nome,String telefone,String email,String cep,Status status,String logradouro,String bairro,String cidade,String uf) {
  @com.fasterxml.jackson.annotation.JsonProperty("tipoDocumento") public String tipoDocumento(){return documento==null?null:documento.length()==11?"CPF":documento.length()==14?"CNPJ":null;}
  @com.fasterxml.jackson.annotation.JsonProperty("statusCliente") public Status statusCliente(){return status;}
 }
 public record Endereco(String logradouro,String bairro,String cidade,String uf) {}
 public record Veiculo(long id,long clienteId,String placa,String marca,String modelo,Integer ano,String clienteNome) {}
 public record DadosOs(long clienteId,@com.fasterxml.jackson.databind.annotation.JsonSerialize(using=DocumentoFormatadoSerializer.class) String clienteDocumento,String clienteNome,long veiculoId,String veiculoPlaca,String marca,String modelo,Integer ano) {}
 @FunctionalInterface public interface VinculoOsVeiculo { boolean possuiOrdens(long id)throws java.io.IOException; default boolean possuiOrdensCliente(long id)throws java.io.IOException{throw new java.io.IOException("Consulta de cliente indisponível");} }
 public enum ExclusaoVeiculo { EXCLUIDO, INEXISTENTE, VINCULADO }
 public enum ResultadoDocumento { ASSOCIADO, CONFLITO, INEXISTENTE }
 private final DataSource db;
 public CustomerRepository(DataSource db){this.db=Objects.requireNonNull(db);}
 public boolean elegivelParaOs(long clienteId,long veiculoId)throws SQLException{
  if(clienteId<=0||veiculoId<=0)throw new IllegalArgumentException("Identificadores inválidos");
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("SELECT EXISTS(SELECT 1 FROM customer_clientes c JOIN customer_veiculos v ON v.cliente_id=c.id WHERE c.id=? AND c.status='ATIVO' AND v.id=?)")){
   p.setLong(1,clienteId);p.setLong(2,veiculoId);try(ResultSet r=p.executeQuery()){r.next();return r.getBoolean(1);}
  }
 }
 public Optional<DadosOs> consultarDadosOs(long clienteId,long veiculoId)throws SQLException{
  if(clienteId<=0||veiculoId<=0)throw new IllegalArgumentException("Identificadores inválidos");
  try(var c=db.getConnection();var q=c.prepareStatement("SELECT c.id,c.documento,c.nome,v.id,v.placa,v.marca,v.modelo,v.ano FROM customer_clientes c JOIN customer_veiculos v ON v.cliente_id=c.id WHERE c.id=? AND v.id=?")){q.setLong(1,clienteId);q.setLong(2,veiculoId);try(var r=q.executeQuery()){return r.next()?Optional.of(new DadosOs(r.getLong(1),r.getString(2),r.getString(3),r.getLong(4),r.getString(5),r.getString(6),r.getString(7),(Integer)r.getObject(8))):Optional.empty();}}
 }
 public long cadastrar(String nome,UUID correlation) throws SQLException {
  return cadastrar(nome,null,correlation);
 }
 public long cadastrar(String nome,String email,UUID correlation) throws SQLException {
  return cadastrarInterno(nome,email,null,null,null,correlation).id();
 }
 public long cadastrarCompleto(String documento,String nome,String telefone,String email,String cep,UUID correlation) throws SQLException {
  return cadastrarCompleto(documento,nome,telefone,email,cep,null,correlation);
 }
 public long cadastrarCompleto(String documento,String nome,String telefone,String email,String cep,Endereco endereco,UUID correlation) throws SQLException {
  return cadastrarCompletoComResposta(documento,nome,telefone,email,cep,endereco,correlation).id();
 }
 public Cliente cadastrarCompletoComResposta(String documento,String nome,String telefone,String email,String cep,Endereco endereco,UUID correlation) throws SQLException {
  String doc=validarCadastroCompleto(documento,nome,telefone,email,cep);
  return cadastrarInterno(nome,email,doc,telefone,cep,endereco,correlation);
 }
 static String validarCadastroCompleto(String documento,String nome,String telefone,String email,String cep){
  String doc=Documento.validar(documento);
  if(nome==null||nome.trim().length()<2||nome.length()>100)throw new IllegalArgumentException("Nome inválido");
  if(telefone!=null&&telefone.length()>20)throw new IllegalArgumentException("Telefone inválido");
  if(cep!=null&&!cep.isEmpty()&&!cep.matches("[0-9]{8}|[0-9]{5}-[0-9]{3}"))throw new IllegalArgumentException("CEP inválido");
  normalizarEmail(email);
  return doc;
 }
 private Cliente cadastrarInterno(String nome,String email,String documento,String telefone,String cep,UUID correlation) throws SQLException {
  return cadastrarInterno(nome,email,documento,telefone,cep,null,correlation);
 }
 private Cliente cadastrarInterno(String nome,String email,String documento,String telefone,String cep,Endereco endereco,UUID correlation) throws SQLException {
  if(nome==null||nome.isBlank()||nome.length()>200)throw new IllegalArgumentException("Nome inválido");Objects.requireNonNull(correlation);
  String emailNormalizado=normalizarEmail(email);
  if(endereco!=null)validarEndereco(endereco);
  try(Connection c=db.getConnection()){c.setAutoCommit(false);try{
   Cliente criado;try(PreparedStatement p=c.prepareStatement("INSERT INTO customer_clientes(nome,email,documento,telefone,cep,logradouro,bairro,cidade,uf,status,versao) VALUES (?,?,?,?,?,?,?,?,?,'ATIVO',1) RETURNING id,documento,nome,telefone,email,cep,status,logradouro,bairro,cidade,uf")){p.setString(1,nome.trim());p.setString(2,emailNormalizado);p.setString(3,documento);p.setString(4,telefone);p.setString(5,cep);p.setString(6,endereco==null?null:endereco.logradouro());p.setString(7,endereco==null?null:endereco.bairro());p.setString(8,endereco==null?null:endereco.cidade());p.setString(9,endereco==null?null:endereco.uf());try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("Cliente não retornado");criado=cliente(r);}}
   historico(c,criado.id(),Status.ATIVO,1);evento(c,criado.id(),Status.ATIVO,1,correlation);c.commit();return criado;
  }catch(Exception e){c.rollback();throw e;}}
 }
 private static void validarEndereco(Endereco endereco){if(endereco.logradouro()!=null&&endereco.logradouro().length()>200||endereco.bairro()!=null&&endereco.bairro().length()>100||endereco.cidade()!=null&&endereco.cidade().length()>100||endereco.uf()!=null&&endereco.uf().length()>2)throw new IllegalArgumentException("Endereço inválido");}
 public boolean atualizarEndereco(long id,String cep,Endereco endereco)throws SQLException{
  if(id<=0||cep==null||!cep.matches("[0-9]{8}|[0-9]{5}-[0-9]{3}")||endereco==null)throw new IllegalArgumentException("Endereço inválido");validarEndereco(endereco);
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("UPDATE customer_clientes SET logradouro=?,bairro=?,cidade=?,uf=? WHERE id=? AND cep=?")){
   p.setString(1,endereco.logradouro());p.setString(2,endereco.bairro());p.setString(3,endereco.cidade());p.setString(4,endereco.uf());p.setLong(5,id);p.setString(6,cep);return p.executeUpdate()==1;
  }
 }
 public boolean preencherEnderecoAusente(long id,String cep,Endereco endereco)throws SQLException{
  if(id<=0||cep==null||!cep.matches("[0-9]{8}|[0-9]{5}-[0-9]{3}")||endereco==null)throw new IllegalArgumentException("Endereço inválido");validarEndereco(endereco);
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("UPDATE customer_clientes SET logradouro=?,bairro=?,cidade=?,uf=? WHERE id=? AND cep=? AND logradouro IS NULL AND bairro IS NULL AND cidade IS NULL AND uf IS NULL")){
   p.setString(1,endereco.logradouro());p.setString(2,endereco.bairro());p.setString(3,endereco.cidade());p.setString(4,endereco.uf());p.setLong(5,id);p.setString(6,cep);return p.executeUpdate()==1;
  }
 }
 /** Atualiza somente o contato; não altera versão nem publica evento de status do cliente. */
 public boolean atualizarEmail(long clienteId,String email)throws SQLException{
  if(clienteId<=0)throw new IllegalArgumentException("Cliente inválido");String endereco=normalizarEmail(email);
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("UPDATE customer_clientes SET email=? WHERE id=?")){p.setString(1,endereco);p.setLong(2,clienteId);return p.executeUpdate()==1;}
 }
 public Optional<Cliente> atualizarCliente(long id,String nome,String telefone,String email)throws SQLException{
  if(id<=0||nome==null||nome.trim().length()<2||nome.length()>100)throw new IllegalArgumentException("Cliente inválido");
  if(telefone!=null&&telefone.length()>20)throw new IllegalArgumentException("Telefone inválido");
  String endereco=normalizarEmail(email);
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("UPDATE customer_clientes SET nome=?,telefone=?,email=? WHERE id=? RETURNING id,documento,nome,telefone,email,cep,status,logradouro,bairro,cidade,uf")){
   p.setString(1,nome.trim());p.setString(2,telefone);p.setString(3,endereco);p.setLong(4,id);
   try(ResultSet r=p.executeQuery()){return r.next()?Optional.of(cliente(r)):Optional.empty();}
  }
 }
 /** Consulta interna de domínio; não disponibiliza, por si, acesso remoto aos dados pessoais. */
 public Optional<Contato> consultarContato(long clienteId)throws SQLException{
  if(clienteId<=0)throw new IllegalArgumentException("Cliente inválido");
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("SELECT nome,email,status FROM customer_clientes WHERE id=?")){p.setLong(1,clienteId);try(ResultSet r=p.executeQuery()){return r.next()?Optional.of(new Contato(clienteId,r.getString(1),r.getString(2),Status.valueOf(r.getString(3)))):Optional.empty();}}
 }
 public Optional<Cliente> buscarPorId(long id)throws SQLException{
  if(id<=0)throw new IllegalArgumentException("Cliente inválido");
  return buscarCliente("id",id);
 }
 public Optional<Cliente> buscarPorDocumento(String documento)throws SQLException{
  return buscarCliente("documento",Documento.validar(documento));
 }
 public ResultadoDocumento associarDocumento(long id,String documento)throws SQLException{
  if(id<=0)throw new IllegalArgumentException("Cliente inválido");String doc=Documento.validar(documento);
  try(Connection c=db.getConnection()){
   try(PreparedStatement p=c.prepareStatement("UPDATE customer_clientes SET documento=? WHERE id=? AND (documento IS NULL OR documento=?)")){
    p.setString(1,doc);p.setLong(2,id);p.setString(3,doc);if(p.executeUpdate()==1)return ResultadoDocumento.ASSOCIADO;
   }
   try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM customer_clientes WHERE id=?")){
    p.setLong(1,id);try(ResultSet r=p.executeQuery()){return r.next()?ResultadoDocumento.CONFLITO:ResultadoDocumento.INEXISTENTE;}
   }
  }
 }
 public List<Cliente> listarClientes(long aposId,int limite)throws SQLException{
  if(aposId<0||limite<1||limite>100)throw new IllegalArgumentException("Paginação inválida");
  return listarClientesInterno(aposId,limite);
 }
 public List<Cliente> listarTodosClientes()throws SQLException{return listarClientesInterno(0,null);}
 private List<Cliente> listarClientesInterno(long aposId,Integer limite)throws SQLException{
  String sql="SELECT id,documento,nome,telefone,email,cep,status,logradouro,bairro,cidade,uf FROM customer_clientes WHERE id>? ORDER BY id"+(limite==null?"":" LIMIT ?");
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement(sql)){
   p.setLong(1,aposId);if(limite!=null)p.setInt(2,limite);try(ResultSet r=p.executeQuery()){
    List<Cliente> clientes=new ArrayList<>();while(r.next())clientes.add(cliente(r));return clientes;
   }
  }
 }
 private static Cliente cliente(ResultSet r)throws SQLException{
  return new Cliente(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),Status.valueOf(r.getString(7)),r.getString(8),r.getString(9),r.getString(10),r.getString(11));
 }
 private Optional<Cliente> buscarCliente(String campo,Object valor)throws SQLException{
  String sql="SELECT id,documento,nome,telefone,email,cep,status,logradouro,bairro,cidade,uf FROM customer_clientes WHERE "+campo+"=?";
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement(sql)){
   p.setObject(1,valor);try(ResultSet r=p.executeQuery()){
    return r.next()?Optional.of(cliente(r)):Optional.empty();
   }
  }
 }
 private static String normalizarEmail(String email){
  if(email==null||email.isBlank())throw new IllegalArgumentException("E-mail obrigatório");String valor=email.trim();int arroba=valor.indexOf('@');
  if(valor.length()>100||arroba<=0||arroba!=valor.lastIndexOf('@')||arroba==valor.length()-1||valor.chars().anyMatch(c->Character.isWhitespace(c)||Character.isISOControl(c)))throw new IllegalArgumentException("E-mail inválido");
  return valor;
 }
 public long cadastrarVeiculo(long clienteId,String placa)throws SQLException{
  if(clienteId<=0||placa==null||placa.isBlank()||placa.trim().length()>10)throw new IllegalArgumentException("Veículo inválido");
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("INSERT INTO customer_veiculos(cliente_id,placa) VALUES (?,?) RETURNING id")){p.setLong(1,clienteId);p.setString(2,placa.trim().toUpperCase(Locale.ROOT));try(ResultSet r=p.executeQuery()){r.next();return r.getLong(1);}}
 }
 public long cadastrarVeiculoCompleto(long clienteId,String placa,String marca,String modelo,Integer ano)throws SQLException{
  return cadastrarVeiculoCompletoComResposta(clienteId,placa,marca,modelo,ano).id();
 }
 public Veiculo cadastrarVeiculoCompletoComResposta(long clienteId,String placa,String marca,String modelo,Integer ano)throws SQLException{
  if(clienteId<=0||placa==null||!placa.matches("(?i)[a-z]{3}-?[0-9][a-z0-9][0-9]{2}"))throw new IllegalArgumentException("Placa inválida");
  validarDadosVeiculo(marca,modelo,ano);
  String normalizada=placa.replace("-","").toUpperCase(Locale.ROOT);
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("INSERT INTO customer_veiculos(cliente_id,placa,marca,modelo,ano) VALUES (?,?,?,?,?) RETURNING id,cliente_id,placa,marca,modelo,ano,(SELECT nome FROM customer_clientes WHERE id=customer_veiculos.cliente_id)")){
   p.setLong(1,clienteId);p.setString(2,normalizada);p.setString(3,marca.trim());p.setString(4,modelo.trim());p.setInt(5,ano);
   try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("Veículo não retornado");return new Veiculo(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5),(Integer)r.getObject(6),r.getString(7));}
  }
 }
 private static void validarDadosVeiculo(String marca,String modelo,Integer ano){
  if(marca==null||marca.trim().length()<2||marca.length()>50||modelo==null||modelo.trim().length()<2||modelo.length()>100||ano==null||ano<1900||ano>2100)throw new IllegalArgumentException("Dados do veículo inválidos");
 }
 public Optional<Veiculo> atualizarVeiculo(long id,String marca,String modelo,Integer ano)throws SQLException{
  if(id<=0)throw new IllegalArgumentException("Veículo inválido");validarDadosVeiculo(marca,modelo,ano);
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("UPDATE customer_veiculos SET marca=?,modelo=?,ano=? WHERE id=? RETURNING id,cliente_id,placa,marca,modelo,ano,(SELECT nome FROM customer_clientes WHERE id=customer_veiculos.cliente_id)")){
   p.setString(1,marca.trim());p.setString(2,modelo.trim());p.setInt(3,ano);p.setLong(4,id);
   try(ResultSet r=p.executeQuery()){return r.next()?Optional.of(new Veiculo(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5),(Integer)r.getObject(6),r.getString(7))):Optional.empty();}
  }
 }
 public Optional<Veiculo> buscarVeiculoPorId(long id)throws SQLException{
  if(id<=0)throw new IllegalArgumentException("Veículo inválido");
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("SELECT v.id,v.cliente_id,v.placa,v.marca,v.modelo,v.ano,c.nome FROM customer_veiculos v JOIN customer_clientes c ON c.id=v.cliente_id WHERE v.id=?")){
   p.setLong(1,id);try(ResultSet r=p.executeQuery()){return r.next()?Optional.of(new Veiculo(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5),(Integer)r.getObject(6),r.getString(7))):Optional.empty();}
  }
 }
 public Optional<Veiculo> buscarVeiculoPorPlaca(String placa)throws SQLException{
  if(placa==null||!placa.matches("(?i)[a-z]{3}-?[0-9][a-z0-9][0-9]{2}"))throw new IllegalArgumentException("Placa inválida");
  String normalizada=placa.replace("-","").toUpperCase(Locale.ROOT);
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement("SELECT v.id,v.cliente_id,v.placa,v.marca,v.modelo,v.ano,c.nome FROM customer_veiculos v JOIN customer_clientes c ON c.id=v.cliente_id WHERE replace(upper(v.placa),'-','')=?")){
   p.setString(1,normalizada);try(ResultSet r=p.executeQuery()){return r.next()?Optional.of(new Veiculo(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5),(Integer)r.getObject(6),r.getString(7))):Optional.empty();}
  }
 }
 /** Requer que todas as instâncias do OS Service utilizem reserva de abertura. */
 public ExclusaoVeiculo excluirVeiculo(long id,VinculoOsVeiculo consulta)throws SQLException,java.io.IOException{
  if(id<=0)throw new IllegalArgumentException("Veículo inválido");Objects.requireNonNull(consulta);
  try(var c=db.getConnection()){c.setAutoCommit(false);try{
   try(var q=c.prepareStatement("SELECT id FROM customer_veiculos WHERE id=? FOR UPDATE")){q.setLong(1,id);try(var r=q.executeQuery()){if(!r.next()){c.commit();return ExclusaoVeiculo.INEXISTENTE;}}}
   try(var q=c.prepareStatement("SELECT 1 FROM customer_reservas_abertura_os WHERE veiculo_id=? AND estado IN ('PENDENTE','CONFIRMADA') LIMIT 1")){q.setLong(1,id);try(var r=q.executeQuery()){if(r.next()){c.commit();return ExclusaoVeiculo.VINCULADO;}}}
   if(consulta.possuiOrdens(id)){c.commit();return ExclusaoVeiculo.VINCULADO;}
   try(var q=c.prepareStatement("DELETE FROM customer_veiculos WHERE id=?")){q.setLong(1,id);if(q.executeUpdate()!=1)throw new SQLException("Veículo não encontrado");}
   c.commit();return ExclusaoVeiculo.EXCLUIDO;
  }catch(SQLException|java.io.IOException|RuntimeException ex){try{c.rollback();}catch(SQLException falha){ex.addSuppressed(falha);}throw ex;}}
 }
 /** A reserva de abertura e o cadastro de veículos devem respeitar o bloqueio do cliente. */
 public ExclusaoVeiculo excluirCliente(long id,VinculoOsVeiculo consulta,UUID correlation)throws SQLException,java.io.IOException{
  if(id<=0)throw new IllegalArgumentException("Cliente inválido");Objects.requireNonNull(consulta);Objects.requireNonNull(correlation);
  try(var c=db.getConnection()){c.setAutoCommit(false);try{
   long versao;try(var q=c.prepareStatement("SELECT versao FROM customer_clientes WHERE id=? FOR UPDATE")){q.setLong(1,id);try(var r=q.executeQuery()){if(!r.next()){c.commit();return ExclusaoVeiculo.INEXISTENTE;}versao=r.getLong(1);}}
   try(var q=c.prepareStatement("SELECT EXISTS(SELECT 1 FROM customer_veiculos WHERE cliente_id=?) OR EXISTS(SELECT 1 FROM customer_reservas_abertura_os WHERE cliente_id=? AND estado IN ('PENDENTE','CONFIRMADA'))")){q.setLong(1,id);q.setLong(2,id);try(var r=q.executeQuery()){r.next();if(r.getBoolean(1)){c.commit();return ExclusaoVeiculo.VINCULADO;}}}
   if(consulta.possuiOrdensCliente(id)){c.commit();return ExclusaoVeiculo.VINCULADO;}
   versao=Math.addExact(versao,1);historico(c,id,Status.INATIVO,versao);eventoExclusao(c,id,versao,correlation);
   try(var q=c.prepareStatement("DELETE FROM customer_clientes WHERE id=?")){q.setLong(1,id);if(q.executeUpdate()!=1)throw new SQLException("Cliente não encontrado");}
   c.commit();return ExclusaoVeiculo.EXCLUIDO;
  }catch(SQLException|java.io.IOException|RuntimeException ex){try{c.rollback();}catch(SQLException falha){ex.addSuppressed(falha);}throw ex;}}
 }
 public List<Veiculo> listarVeiculos(Long clienteId,long aposId,int limite)throws SQLException{
  if((clienteId!=null&&clienteId<=0)||aposId<0||limite<1||limite>100)throw new IllegalArgumentException("Paginação inválida");
  return listarVeiculosInterno(clienteId,aposId,limite);
 }
 public List<Veiculo> listarTodosVeiculos(Long clienteId)throws SQLException{if(clienteId!=null&&clienteId<=0)throw new IllegalArgumentException("Cliente inválido");return listarVeiculosInterno(clienteId,0,null);}
 private List<Veiculo> listarVeiculosInterno(Long clienteId,long aposId,Integer limite)throws SQLException{
  String sql="SELECT v.id,v.cliente_id,v.placa,v.marca,v.modelo,v.ano,c.nome FROM customer_veiculos v JOIN customer_clientes c ON c.id=v.cliente_id WHERE v.id>?"+(clienteId==null?"":" AND v.cliente_id=?")+" ORDER BY v.id"+(limite==null?"":" LIMIT ?");
  try(Connection c=db.getConnection();PreparedStatement p=c.prepareStatement(sql)){
   p.setLong(1,aposId);int pos=2;if(clienteId!=null)p.setLong(pos++,clienteId);if(limite!=null)p.setInt(pos,limite);
   try(ResultSet r=p.executeQuery()){
    List<Veiculo> veiculos=new ArrayList<>();while(r.next())veiculos.add(new Veiculo(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5),(Integer)r.getObject(6),r.getString(7)));return veiculos;
   }
  }
 }
 public boolean alterarStatus(long id,Status status,UUID correlation)throws SQLException{
  if(id<=0)throw new IllegalArgumentException("Cliente inválido");Objects.requireNonNull(status);Objects.requireNonNull(correlation);
  try(Connection c=db.getConnection()){c.setAutoCommit(false);try{
   Status atual;long versao;try(PreparedStatement p=c.prepareStatement("SELECT status,versao FROM customer_clientes WHERE id=? FOR UPDATE")){p.setLong(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("Cliente inexistente");atual=Status.valueOf(r.getString(1));versao=r.getLong(2);}}
   if(atual==status){c.commit();return false;}versao=Math.addExact(versao,1);
   try(PreparedStatement p=c.prepareStatement("UPDATE customer_clientes SET status=?,versao=? WHERE id=?")){p.setString(1,status.name());p.setLong(2,versao);p.setLong(3,id);p.executeUpdate();}
   historico(c,id,status,versao);evento(c,id,status,versao,correlation);c.commit();return true;
  }catch(Exception e){c.rollback();throw e;}}
 }
 public void republicarStatus(long id,UUID correlation)throws SQLException{
  if(id<=0)throw new IllegalArgumentException("Cliente inválido");Objects.requireNonNull(correlation);
  try(Connection c=db.getConnection()){c.setAutoCommit(false);try{
   try(PreparedStatement p=c.prepareStatement("SELECT status,versao FROM customer_clientes WHERE id=? FOR UPDATE")){p.setLong(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("Cliente inexistente");evento(c,id,Status.valueOf(r.getString(1)),r.getLong(2),correlation);}}c.commit();
  }catch(Exception e){c.rollback();throw e;}}
 }
 private static void historico(Connection c,long id,Status s,long v)throws SQLException{try(PreparedStatement p=c.prepareStatement("INSERT INTO customer_status_historico(cliente_id,status,versao) VALUES (?,?,?)")){p.setLong(1,id);p.setString(2,s.name());p.setLong(3,v);p.executeUpdate();}}
 private static void evento(Connection c,long id,Status s,long v,UUID correlation)throws SQLException{try(PreparedStatement p=c.prepareStatement("INSERT INTO customer_outbox(id,cliente_id,status,versao,correlation_id) VALUES (?,?,?,?,?)")){p.setObject(1,UUID.randomUUID());p.setLong(2,id);p.setString(3,s.name());p.setLong(4,v);p.setObject(5,correlation);p.executeUpdate();}}
 private static void eventoExclusao(Connection c,long id,long v,UUID correlation)throws SQLException{try(PreparedStatement p=c.prepareStatement("INSERT INTO customer_outbox(id,cliente_id,status,versao,correlation_id) VALUES (?,?,'EXCLUIDO',?,?)")){p.setObject(1,UUID.randomUUID());p.setLong(2,id);p.setLong(3,v);p.setObject(4,correlation);p.executeUpdate();}}
}
