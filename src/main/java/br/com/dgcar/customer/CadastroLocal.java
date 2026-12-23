package br.com.dgcar.customer;

import br.com.dgcar.customer.security.AutorizadorLocal;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.UUID;

/** Cadastro local com o modelo atual; não representa o cadastro completo da Fase 3. */
final class CadastroLocal {
    private static final ObjectMapper JSON = new ObjectMapper()
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private static final int LIMITE = 4096;
    private CadastroLocal() {}

    record Cliente(String documento, String nome, String telefone, String email, String cep, String logradouro, String bairro, String cidade, String uf) {}
    record Veiculo(Long clienteId, String placa, String marca, String modelo, Integer ano) {}
    record AtualizacaoCliente(String nome, String telefone, String email, String documento, String cep) {}
    record AtualizacaoVeiculo(String marca, String modelo, Integer ano, String placa, Long clienteId) {}
    record DocumentoCliente(String documento) {}

    static void tratar(HttpExchange e, CustomerRepository repo, AutorizadorLocal auth, boolean veiculo, java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep) throws IOException {
        tratar(e,repo,auth,veiculo,consultaCep,null);
    }
    static void tratar(HttpExchange e, CustomerRepository repo, AutorizadorLocal auth, boolean veiculo, java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep,CustomerRepository.VinculoOsVeiculo consultaOs) throws IOException {
        try (e) {
            var autorizacao = auth.autorizar(e.getRequestHeaders().get("Authorization"));
            if (autorizacao == AutorizadorLocal.Resultado.NAO_AUTENTICADO) {
                e.getResponseHeaders().set("WWW-Authenticate", "Bearer"); responder(e, 401, "{}"); return;
            }
            if (autorizacao == AutorizadorLocal.Resultado.PROIBIDO) { responder(e, 403, "{}"); return; }
            if (veiculo && "DELETE".equals(e.getRequestMethod())) { excluirVeiculo(e,repo,consultaOs); return; }
            if (!veiculo && "DELETE".equals(e.getRequestMethod())) { excluirCliente(e,repo,consultaOs); return; }
            if (veiculo && "GET".equals(e.getRequestMethod())) { consultarVeiculo(e,repo); return; }
            if (veiculo && "PUT".equals(e.getRequestMethod())) { atualizarVeiculo(e,repo); return; }
            if (!veiculo && "GET".equals(e.getRequestMethod())) { consultar(e, repo); return; }
            if (!veiculo && "PUT".equals(e.getRequestMethod())) { atualizar(e, repo); return; }
            if (!veiculo && "POST".equals(e.getRequestMethod()) && e.getRequestURI().getRawPath().endsWith("/inativacao")) { inativar(e, repo); return; }
            if (!veiculo && "POST".equals(e.getRequestMethod()) && e.getRequestURI().getRawPath().endsWith("/documento")) { associarDocumento(e, repo); return; }
            if (!veiculo && "POST".equals(e.getRequestMethod()) && e.getRequestURI().getRawPath().equals("/v1/clientes/enderecos/reprocessamento")) { reprocessarEnderecos(e,repo,consultaCep); return; }
            if (!veiculo && "POST".equals(e.getRequestMethod()) && e.getRequestURI().getRawPath().endsWith("/endereco/atualizacao")) { atualizarEndereco(e,repo,consultaCep); return; }
            if (!e.getRequestURI().getRawPath().equals(veiculo ? "/v1/veiculos" : "/v1/clientes") || e.getRequestURI().getRawQuery() != null) {
                responder(e, 404, "{}"); return;
            }
            if (!"POST".equals(e.getRequestMethod())) {
                e.getResponseHeaders().set("Allow", "POST"); responder(e, 405, "{}"); return;
            }
            var tipo = e.getRequestHeaders().getFirst("Content-Type");
            if (tipo == null || !tipo.split(";", 2)[0].trim().equalsIgnoreCase("application/json")) { responder(e, 415, "{}"); return; }
            byte[] corpo = e.getRequestBody().readNBytes(LIMITE + 1);
            if (corpo.length > LIMITE) { responder(e, 413, "{}"); return; }
            try {
                Object criado;
                if (veiculo) {
                    Veiculo dados = JSON.readValue(corpo, Veiculo.class);
                    if (dados == null || dados.clienteId() == null) throw new IllegalArgumentException();
                    criado = repo.cadastrarVeiculoCompletoComResposta(dados.clienteId(), dados.placa(), dados.marca(), dados.modelo(), dados.ano());
                } else {
                    Cliente dados = JSON.readValue(corpo, Cliente.class);
                    if (dados == null) throw new IllegalArgumentException();
                    CustomerRepository.validarCadastroCompleto(dados.documento(),dados.nome(),dados.telefone(),dados.email(),dados.cep());
                    var endereco=enderecoParaCadastro(dados,consultaCep);
                    criado = repo.cadastrarCompletoComResposta(dados.documento(), dados.nome(), dados.telefone(), dados.email(), cepParaCadastro(dados.cep(),endereco), endereco.orElse(null), UUID.randomUUID());
                }
                responder(e, 201, JSON.writeValueAsString(criado));
            } catch (com.fasterxml.jackson.core.JacksonException | IllegalArgumentException ex) {
                responder(e, 400, "{}");
            } catch (SQLException ex) {
                String estado = ex.getSQLState();
                responder(e, veiculo && "23503".equals(estado) ? 404 : "23505".equals(estado) || "23503".equals(estado) ? 409 : 503, "{}");
            }
        }
    }

    static String cepParaCadastro(String cep,java.util.Optional<CustomerRepository.Endereco> endereco){return endereco.isPresent()?cep:null;}

    static java.util.Optional<CustomerRepository.Endereco> enderecoParaCadastro(Cliente dados,java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep){
        if(java.util.stream.Stream.of(dados.logradouro(),dados.bairro(),dados.cidade(),dados.uf()).anyMatch(s->s!=null&&!s.isBlank()))
            return java.util.Optional.of(new CustomerRepository.Endereco(dados.logradouro(),dados.bairro(),dados.cidade(),dados.uf()));
        return dados.cep()==null||dados.cep().isBlank()?java.util.Optional.empty():consultaCep.apply(dados.cep());
    }

    private static void excluirVeiculo(HttpExchange e,CustomerRepository repo,CustomerRepository.VinculoOsVeiculo consultaOs)throws IOException{
        if(consultaOs==null){responder(e,404,"{}");return;}
        String caminho=e.getRequestURI().getRawPath();if(!caminho.matches("/v1/veiculos/[1-9][0-9]*")||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
        if(e.getRequestBody().read()!=-1){responder(e,400,"{}");return;}
        try{long id=Long.parseLong(caminho.substring("/v1/veiculos/".length()));var resultado=repo.excluirVeiculo(id,consultaOs);switch(resultado){case EXCLUIDO -> {e.getResponseHeaders().set("Cache-Control","no-store");e.sendResponseHeaders(204,-1);}case INEXISTENTE -> responder(e,404,"{}");case VINCULADO -> responder(e,409,"{}");}}
        catch(NumberFormatException ex){responder(e,400,"{}");}catch(SQLException|IOException ex){responder(e,503,"{}");}
    }

    private static void excluirCliente(HttpExchange e,CustomerRepository repo,CustomerRepository.VinculoOsVeiculo consultaOs)throws IOException{
        if(consultaOs==null){responder(e,404,"{}");return;}
        String caminho=e.getRequestURI().getRawPath();if(!caminho.matches("/v1/clientes/[1-9][0-9]*")||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
        if(e.getRequestBody().read()!=-1){responder(e,400,"{}");return;}
        try{long id=Long.parseLong(caminho.substring("/v1/clientes/".length()));var resultado=repo.excluirCliente(id,consultaOs,UUID.randomUUID());switch(resultado){case EXCLUIDO -> {e.getResponseHeaders().set("Cache-Control","no-store");e.sendResponseHeaders(204,-1);}case INEXISTENTE -> responder(e,404,"{}");case VINCULADO -> responder(e,409,"{}");}}
        catch(NumberFormatException ex){responder(e,400,"{}");}catch(SQLException|IOException ex){responder(e,503,"{}");}
    }

    private static void reprocessarEnderecos(HttpExchange e,CustomerRepository repo,java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep)throws IOException {
        if(e.getRequestBody().read()!=-1){responder(e,400,"{}");return;}
        try{var pagina=paginacao(e.getRequestURI().getRawQuery(),10);if(pagina.limite()<1||pagina.limite()>20)throw new IllegalArgumentException();
            var clientes=repo.listarClientes(pagina.aposId(),pagina.limite()+1);boolean haMais=clientes.size()>pagina.limite();var resultado=JSON.createObjectNode();var itens=resultado.putArray("resultados");long ultimo=pagina.aposId();
            for(int i=0;i<Math.min(clientes.size(),pagina.limite());i++){
                var cliente=clientes.get(i);ultimo=cliente.id();String estado;
                if(cliente.logradouro()!=null||cliente.bairro()!=null||cliente.cidade()!=null||cliente.uf()!=null)estado="JA_PREENCHIDO";
                else if(cliente.cep()==null||!cliente.cep().matches("[0-9]{8}|[0-9]{5}-[0-9]{3}"))estado="SEM_CEP_VALIDO";
                else {var endereco=consultaCep.apply(cliente.cep());if(endereco.isEmpty()||!enderecoUtil(endereco.get()))estado="NAO_OBTIDO";else estado=repo.preencherEnderecoAusente(cliente.id(),cliente.cep(),endereco.get())?"ATUALIZADO":"ALTERADO_CONCORRENTEMENTE";}
                itens.addObject().put("clienteId",cliente.id()).put("resultado",estado);
            }
            resultado.put("haMais",haMais);if(haMais)resultado.put("proximoAposId",ultimo);else resultado.putNull("proximoAposId");responder(e,200,resultado.toString());
        }catch(IllegalArgumentException ex){responder(e,400,"{}");}catch(SQLException ex){responder(e,503,"{}");}
    }

    private static void atualizarEndereco(HttpExchange e,CustomerRepository repo,java.util.function.Function<String,java.util.Optional<CustomerRepository.Endereco>> consultaCep)throws IOException {
        String caminho=e.getRequestURI().getRawPath(),sufixo="/endereco/atualizacao";
        if(!caminho.matches("/v1/clientes/[1-9][0-9]*/endereco/atualizacao")||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
        if(e.getRequestBody().read()!=-1){responder(e,400,"{}");return;}
        try{long id=Long.parseLong(caminho.substring("/v1/clientes/".length(),caminho.length()-sufixo.length()));var cliente=repo.buscarPorId(id);
            if(cliente.isEmpty()){responder(e,404,"{}");return;}String cep=cliente.get().cep();
            if(cep==null||!cep.matches("[0-9]{8}|[0-9]{5}-[0-9]{3}")){responder(e,409,"{}");return;}
            var endereco=consultaCep.apply(cep);if(endereco.isEmpty()||!enderecoUtil(endereco.get())){responder(e,503,"{}");return;}
            if(!repo.atualizarEndereco(id,cep,endereco.get())){responder(e,409,"{}");return;}responder(e,200,"{}");
        }catch(IllegalArgumentException ex){responder(e,400,"{}");}catch(SQLException ex){responder(e,503,"{}");}
    }
    private static boolean enderecoUtil(CustomerRepository.Endereco e){return java.util.stream.Stream.of(e.logradouro(),e.bairro(),e.cidade(),e.uf()).anyMatch(s->s!=null&&!s.isBlank());}

    private static void associarDocumento(HttpExchange e,CustomerRepository repo)throws IOException {
        String caminho=e.getRequestURI().getRawPath();
        if(!caminho.matches("/v1/clientes/[1-9][0-9]*/documento")||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
        String tipo=e.getRequestHeaders().getFirst("Content-Type");
        if(tipo==null||!tipo.split(";",2)[0].trim().equalsIgnoreCase("application/json")){responder(e,415,"{}");return;}
        byte[] corpo=e.getRequestBody().readNBytes(LIMITE+1);if(corpo.length>LIMITE){responder(e,413,"{}");return;}
        try {
            long id=Long.parseLong(caminho.substring("/v1/clientes/".length(),caminho.length()-"/documento".length()));
            DocumentoCliente dados=JSON.readValue(corpo,DocumentoCliente.class);if(dados==null)throw new IllegalArgumentException();
            var resultado=repo.associarDocumento(id,dados.documento());
            responder(e,switch(resultado){case ASSOCIADO->200;case CONFLITO->409;case INEXISTENTE->404;},"{}");
        } catch(com.fasterxml.jackson.core.JacksonException|IllegalArgumentException ex){responder(e,400,"{}");}
        catch(SQLException ex){responder(e,"23505".equals(ex.getSQLState())?409:503,"{}");}
    }

    private static void atualizarVeiculo(HttpExchange e,CustomerRepository repo)throws IOException {
        String caminho=e.getRequestURI().getRawPath();
        if(!caminho.matches("/v1/veiculos/[1-9][0-9]*")||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
        String tipo=e.getRequestHeaders().getFirst("Content-Type");
        if(tipo==null||!tipo.split(";",2)[0].trim().equalsIgnoreCase("application/json")){responder(e,415,"{}");return;}
        byte[] corpo=e.getRequestBody().readNBytes(LIMITE+1);
        if(corpo.length>LIMITE){responder(e,413,"{}");return;}
        try{
            long id=Long.parseLong(caminho.substring("/v1/veiculos/".length()));
            AtualizacaoVeiculo dados=JSON.readValue(corpo,AtualizacaoVeiculo.class);
            if(dados==null)throw new IllegalArgumentException();
            if(dados.placa()!=null||dados.clienteId()!=null){
                if(dados.placa()==null||!dados.placa().matches("(?i)[a-z]{3}-?[0-9][a-z0-9][0-9]{2}")||dados.clienteId()==null)throw new IllegalArgumentException();
            }
            var veiculo=repo.atualizarVeiculo(id,dados.marca(),dados.modelo(),dados.ano());
            if(veiculo.isEmpty()){responder(e,404,"{}");return;}
            responder(e,200,JSON.writeValueAsString(veiculo.get()));
        }catch(com.fasterxml.jackson.core.JacksonException|IllegalArgumentException ex){responder(e,400,"{}");}
        catch(SQLException ex){responder(e,503,"{}");}
    }

    private static void consultarVeiculo(HttpExchange e,CustomerRepository repo)throws IOException {
        String caminho=e.getRequestURI().getRawPath();
        try {
            if(caminho.equals("/v1/veiculos")||caminho.matches("/v1/veiculos/cliente/[1-9][0-9]*")){
                Long clienteId=caminho.equals("/v1/veiculos")?null:Long.parseLong(caminho.substring("/v1/veiculos/cliente/".length()));
                if(e.getRequestURI().getRawQuery()==null){responder(e,200,JSON.writeValueAsString(repo.listarTodosVeiculos(clienteId)));return;}
                var pagina=paginacao(e.getRequestURI().getRawQuery());
                responder(e,200,JSON.writeValueAsString(repo.listarVeiculos(clienteId,pagina.aposId(),pagina.limite())));return;
            }
            if(e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
            java.util.Optional<CustomerRepository.Veiculo> veiculo;
            if(caminho.matches("/v1/veiculos/placa/[a-zA-Z0-9-]+")){
                veiculo=repo.buscarVeiculoPorPlaca(caminho.substring("/v1/veiculos/placa/".length()));
            }else if(caminho.matches("/v1/veiculos/[1-9][0-9]*")){
                veiculo=repo.buscarVeiculoPorId(Long.parseLong(caminho.substring("/v1/veiculos/".length())));
            }else{responder(e,404,"{}");return;}
            if(veiculo.isEmpty()){responder(e,404,"{}");return;}
            responder(e,200,JSON.writeValueAsString(veiculo.get()));
        } catch(IllegalArgumentException ex){responder(e,400,"{}");}
        catch(SQLException ex){responder(e,503,"{}");}
    }

    private static void inativar(HttpExchange e,CustomerRepository repo)throws IOException {
        String caminho=e.getRequestURI().getRawPath();
        if(!caminho.matches("/v1/clientes/[1-9][0-9]*/inativacao")||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
        try {
            long id=Long.parseLong(caminho.substring("/v1/clientes/".length(),caminho.length()-"/inativacao".length()));
            boolean alterado=repo.alterarStatus(id,CustomerRepository.Status.INATIVO,UUID.randomUUID());
            responder(e,200,"{\"status\":\"INATIVO\",\"alterado\":"+alterado+"}");
        } catch(NumberFormatException ex){responder(e,400,"{}");}
        catch(IllegalArgumentException ex){responder(e,404,"{}");}
        catch(SQLException ex){responder(e,503,"{}");}
    }

    private static void atualizar(HttpExchange e,CustomerRepository repo)throws IOException {
        String caminho=e.getRequestURI().getRawPath();
        if(!caminho.matches("/v1/clientes/[1-9][0-9]*")||e.getRequestURI().getRawQuery()!=null){responder(e,404,"{}");return;}
        String tipo=e.getRequestHeaders().getFirst("Content-Type");
        if(tipo==null||!tipo.split(";",2)[0].trim().equalsIgnoreCase("application/json")){responder(e,415,"{}");return;}
        byte[] corpo=e.getRequestBody().readNBytes(LIMITE+1);
        if(corpo.length>LIMITE){responder(e,413,"{}");return;}
        try {
            long id=Long.parseLong(caminho.substring("/v1/clientes/".length()));
            AtualizacaoCliente dados=JSON.readValue(corpo,AtualizacaoCliente.class);
            if(dados==null)throw new IllegalArgumentException();
            if(dados.documento()!=null||dados.cep()!=null){
                if(dados.documento()==null||!dados.documento().matches("[0-9./-]{11,18}")||dados.cep()!=null&&!dados.cep().matches("^$|^[0-9-]{8,9}$"))throw new IllegalArgumentException();
            }
            var cliente=repo.atualizarCliente(id,dados.nome(),dados.telefone(),dados.email());
            if(cliente.isEmpty()){responder(e,404,"{}");return;}
            responder(e,200,JSON.writeValueAsString(cliente.get()));
        } catch(com.fasterxml.jackson.core.JacksonException|IllegalArgumentException ex){responder(e,400,"{}");}
        catch(SQLException ex){responder(e,503,"{}");}
    }

    private static void consultar(HttpExchange e, CustomerRepository repo) throws IOException {
        String caminho=e.getRequestURI().getRawPath();
        try {
            if (caminho.equals("/v1/clientes")) { listar(e,repo); return; }
            if (e.getRequestURI().getRawQuery()!=null) { responder(e,404,"{}"); return; }
            java.util.Optional<CustomerRepository.Cliente> cliente;
            if (caminho.matches("/v1/clientes/[1-9][0-9]*")) {
                cliente=repo.buscarPorId(Long.parseLong(caminho.substring("/v1/clientes/".length())));
            } else if (caminho.matches("/v1/clientes/documento/(?:[0-9.\\-]|%2[fF]){11,24}")) {
                String documento=java.net.URLDecoder.decode(caminho.substring("/v1/clientes/documento/".length()),StandardCharsets.UTF_8);
                cliente=repo.buscarPorDocumento(documento);
            } else { responder(e,404,"{}"); return; }
            if (cliente.isEmpty()) { responder(e,404,"{}"); return; }
            responder(e,200,JSON.writeValueAsString(cliente.get()));
        } catch (IllegalArgumentException ex) { responder(e,400,"{}"); }
        catch (SQLException ex) { responder(e,503,"{}"); }
    }

    private static void listar(HttpExchange e, CustomerRepository repo) throws IOException, SQLException {
        if(e.getRequestURI().getRawQuery()==null){responder(e,200,JSON.writeValueAsString(repo.listarTodosClientes()));return;}
        var pagina=paginacao(e.getRequestURI().getRawQuery());
        responder(e,200,JSON.writeValueAsString(repo.listarClientes(pagina.aposId(),pagina.limite())));
    }

    private record Paginacao(long aposId,int limite) {}
    private static Paginacao paginacao(String query) {
        return paginacao(query,50);
    }
    private static Paginacao paginacao(String query,int padrao) {
        long aposId=0; int limite=padrao;
        boolean viuId=false,viuLimite=false;
        if(query!=null){
            for(String parametro:query.split("&",-1)){
                String[] par=parametro.split("=",-1);
                if(par.length!=2 || !par[1].matches("0|[1-9][0-9]*")) throw new IllegalArgumentException();
                if(par[0].equals("aposId") && !viuId){aposId=Long.parseLong(par[1]);viuId=true;}
                else if(par[0].equals("limite") && !viuLimite){limite=Integer.parseInt(par[1]);viuLimite=true;}
                else throw new IllegalArgumentException();
            }
        }
        return new Paginacao(aposId,limite);
    }

    private static void responder(HttpExchange e, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        e.getResponseHeaders().set("Cache-Control", "no-store");
        e.sendResponseHeaders(status, bytes.length);
        try (var out = e.getResponseBody()) { out.write(bytes); }
    }
}
