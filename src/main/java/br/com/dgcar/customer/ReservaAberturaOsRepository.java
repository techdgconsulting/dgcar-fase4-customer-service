package br.com.dgcar.customer;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;

/** Registro local preparatório; ainda não é acionado pelo fluxo de abertura. */
public final class ReservaAberturaOsRepository {
 public enum Estado { PENDENTE, CONFIRMADA, CANCELADA }
 public record Reserva(UUID requisicaoId,long clienteId,long veiculoId,Estado estado,UUID osId){}
 public record Pendente(UUID requisicaoId,long clienteId,long veiculoId,java.time.Instant criadaEm){}
 public record Pendentes(java.util.List<Pendente> reservas,boolean haMais){}
 public static final class Conflito extends IllegalStateException {public Conflito(){super("Reserva conflitante ou encerrada");}}
 public static final class Inelegivel extends IllegalStateException {public Inelegivel(){super("Cliente ou veículo indisponível");}}
 private final DataSource banco;
 public ReservaAberturaOsRepository(DataSource banco){this.banco=Objects.requireNonNull(banco);}
 public Reserva reservar(UUID requisicao,long cliente,long veiculo)throws SQLException{
  Objects.requireNonNull(requisicao);if(cliente<=0||veiculo<=0)throw new IllegalArgumentException("Identificadores inválidos");
  try(var c=banco.getConnection()){c.setAutoCommit(false);try{
   Reserva anterior=obter(c,requisicao,true);if(anterior!=null){if(anterior.clienteId()!=cliente||anterior.veiculoId()!=veiculo||anterior.estado()==Estado.CANCELADA)throw new Conflito();c.commit();return anterior;}
   try(var q=c.prepareStatement("SELECT status,exclusao_em_curso FROM customer_clientes WHERE id=? FOR UPDATE")){q.setLong(1,cliente);try(var r=q.executeQuery()){if(!r.next()||!"ATIVO".equals(r.getString(1))||r.getBoolean(2))throw new Inelegivel();}}
   try(var q=c.prepareStatement("SELECT cliente_id,exclusao_em_curso FROM customer_veiculos WHERE id=? FOR UPDATE")){q.setLong(1,veiculo);try(var r=q.executeQuery()){if(!r.next()||r.getLong(1)!=cliente||r.getBoolean(2))throw new Inelegivel();}}
   try(var q=c.prepareStatement("INSERT INTO customer_reservas_abertura_os(requisicao_id,cliente_id,cliente_id_original,veiculo_id,veiculo_id_original,estado) VALUES (?,?,?,?,?,'PENDENTE') ON CONFLICT(requisicao_id) DO NOTHING")){q.setObject(1,requisicao);q.setLong(2,cliente);q.setLong(3,cliente);q.setLong(4,veiculo);q.setLong(5,veiculo);q.executeUpdate();}
   Reserva atual=obter(c,requisicao,true);if(atual==null||atual.clienteId()!=cliente||atual.veiculoId()!=veiculo||atual.estado()==Estado.CANCELADA)throw new Conflito();c.commit();return atual;
  }catch(SQLException|RuntimeException ex){try{c.rollback();}catch(SQLException falha){ex.addSuppressed(falha);}throw ex;}}
 }
 public Reserva confirmar(UUID requisicao,UUID os)throws SQLException{return transicionar(requisicao,Objects.requireNonNull(os),Estado.CONFIRMADA);}
 public Reserva cancelar(UUID requisicao)throws SQLException{return transicionar(requisicao,null,Estado.CANCELADA);}
 /** Confere os vínculos sob a mesma trava que efetua o cancelamento. */
 public Reserva cancelarSeCorresponde(UUID requisicao,long cliente,long veiculo)throws SQLException{
  Objects.requireNonNull(requisicao);if(cliente<=0||veiculo<=0)throw new IllegalArgumentException("Identificadores inválidos");
  try(var c=banco.getConnection()){c.setAutoCommit(false);try{
   Reserva atual=obter(c,requisicao,true);if(atual==null)throw new IllegalArgumentException("Reserva inexistente");
   if(atual.clienteId()!=cliente||atual.veiculoId()!=veiculo||atual.estado()==Estado.CONFIRMADA)throw new Conflito();
   if(atual.estado()==Estado.CANCELADA){c.commit();return atual;}
   try(var q=c.prepareStatement("UPDATE customer_reservas_abertura_os SET estado='CANCELADA',atualizada_em=clock_timestamp() WHERE requisicao_id=?")){q.setObject(1,requisicao);if(q.executeUpdate()!=1)throw new SQLException("Reserva não encontrada");}
   var resultado=new Reserva(requisicao,cliente,veiculo,Estado.CANCELADA,null);c.commit();return resultado;
  }catch(SQLException|RuntimeException ex){try{c.rollback();}catch(SQLException falha){ex.addSuppressed(falha);}throw ex;}}
 }
 private Reserva transicionar(UUID requisicao,UUID os,Estado desejado)throws SQLException{
  Objects.requireNonNull(requisicao);try(var c=banco.getConnection()){c.setAutoCommit(false);try{
   Reserva atual=obter(c,requisicao,true);if(atual==null)throw new IllegalArgumentException("Reserva inexistente");
   if(atual.estado()==desejado){if(!Objects.equals(atual.osId(),os))throw new Conflito();c.commit();return atual;}
   if(atual.estado()!=Estado.PENDENTE)throw new Conflito();
   try(var q=c.prepareStatement("UPDATE customer_reservas_abertura_os SET estado=?,os_id=?,atualizada_em=clock_timestamp() WHERE requisicao_id=?")){q.setString(1,desejado.name());q.setObject(2,os);q.setObject(3,requisicao);try{q.executeUpdate();}catch(SQLException ex){if("23505".equals(ex.getSQLState()))throw new Conflito();throw ex;}}
   var resultado=new Reserva(requisicao,atual.clienteId(),atual.veiculoId(),desejado,os);c.commit();return resultado;
  }catch(SQLException|RuntimeException ex){try{c.rollback();}catch(SQLException falha){ex.addSuppressed(falha);}throw ex;}}
 }
 public Reserva consultar(UUID requisicao)throws SQLException{Objects.requireNonNull(requisicao);try(var c=banco.getConnection()){return obter(c,requisicao,false);}}
 public Pendentes listarPendentes(UUID apos)throws SQLException{
  try(var c=banco.getConnection();var q=c.prepareStatement("SELECT requisicao_id,cliente_id,veiculo_id,criada_em FROM customer_reservas_abertura_os WHERE estado='PENDENTE' AND (?::uuid IS NULL OR requisicao_id>?::uuid) ORDER BY requisicao_id LIMIT 101")){q.setObject(1,apos);q.setObject(2,apos);try(var r=q.executeQuery()){var itens=new java.util.ArrayList<Pendente>();boolean mais=false;while(r.next()){if(itens.size()==100){mais=true;break;}itens.add(new Pendente(r.getObject(1,UUID.class),r.getLong(2),r.getLong(3),r.getTimestamp(4).toInstant()));}return new Pendentes(java.util.List.copyOf(itens),mais);}}
 }
 private static Reserva obter(Connection c,UUID requisicao,boolean bloquear)throws SQLException{
  try(var q=c.prepareStatement("SELECT cliente_id_original,veiculo_id_original,estado,os_id FROM customer_reservas_abertura_os WHERE requisicao_id=?"+(bloquear?" FOR UPDATE":""))){q.setObject(1,requisicao);try(var r=q.executeQuery()){return r.next()?new Reserva(requisicao,r.getLong(1),r.getLong(2),Estado.valueOf(r.getString(3)),r.getObject(4,UUID.class)):null;}}
 }
}
