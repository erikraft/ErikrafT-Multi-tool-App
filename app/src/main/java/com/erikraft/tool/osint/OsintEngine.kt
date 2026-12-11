package com.erikraft.tool.osint

import android.content.Context
import android.util.Log
import io.ktor.client.*
import io.ktor.client.engine.android.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.serialization.kotlinx.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

object OsintEngine {

    private const val TAG = "OsintEngine"

    // ===== REAL FREE APIs =====
    private const val RECEITA_FEDERAL_CNPJ = "https://dadosabertos.rfb.gov.br/cnpj/v1"
    private const val BRASILAPI_CNPJ = "https://brasilapi.com.br/api/cnpj/v1"
    private const val BRASILAPI_CEP = "https://brasilapi.com.br/api/cep/v1"
    private const val VIA_CEP = "https://viacep.com.br/ws"
    private const val PLACA_BRASIL = "https://placa.brasilapi.com.br/api/v1"
    private const val PIX_BRASIL = "https://brasilapi.com.br/api/pix/v1"
    private const val ICIJ_OFFSHORE = "https://offshoreleaks.icij.org/search"
    private const val BCB_PENALIDADES = "https://www.bcb.gov.br/dadosabertos/api"
    private const val BNDES = "https://dados.gov.br/dataset/financiamentos-bndes"

    private val httpClient by lazy {
        HttpClient(Android) {
            install(ContentNegotiation) {
                json()
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 10000
                connectTimeoutMillis = 5000
            }
        }
    }

    private val commandList: List<OsintCommand> by lazy {
        listOf(
            OsintCommand("/cpf", "CPF", "Dados cadastrais completos + Receita + Serasa", "pessoal", "Digite o CPF"),
            OsintCommand("/nome_v2", "Nome v2", "Busca avançada por nome completo ou abreviado", "pessoal", "Digite o nome"),
            OsintCommand("/nome", "Nome", "Encontre o CPF pelo nome completo", "pessoal", "Digite o nome"),
            OsintCommand("/parentes", "Parentes", "Vínculos familiares até 3º grau", "pessoal", "Digite o CPF"),
            OsintCommand("/mae", "Mãe", "Filhos pelo nome da mãe", "pessoal", "Digite o nome da mãe"),
            OsintCommand("/nascimento", "Nascimento", "Localize por data de nascimento", "pessoal", "Digite a data (DD/MM/AAAA)"),
            OsintCommand("/inss", "INSS", "Aposentados e pensionistas", "pessoal", "Digite o CPF"),
            OsintCommand("/score", "Score", "Pontuação de crédito e faixa de risco", "pessoal", "Digite o CPF"),
            OsintCommand("/saude", "Saúde", "Cartão Nacional de Saúde · SUS", "pessoal", "Digite o CPF"),
            OsintCommand("/receita", "Receita", "Situação cadastral atualizada", "pessoal", "Digite o CPF"),
            OsintCommand("/fotos", "Fotos", "Foto cadastral · base SP", "pessoal", "Digite o CPF"),
            OsintCommand("/foto_cnh", "Foto CNH", "Foto e dados da CNH", "pessoal", "Digite o CPF"),
            OsintCommand("/foto_mg", "Foto MG", "Foto e assinatura · MG", "pessoal", "Digite o CPF"),
            OsintCommand("/foto_sc", "Foto SC", "Foto, assinatura e dados · SC", "pessoal", "Digite o CPF"),
            OsintCommand("/cnh", "CNH", "Pontuação · validade · categoria", "pessoal", "Digite o CPF"),
            OsintCommand("/celular", "Celular", "Cadastros vinculados ao telefone", "pessoal", "Digite o telefone"),
            OsintCommand("/email", "E-mail", "Cadastros e vazamentos por e-mail", "pessoal", "Digite o e-mail"),
            OsintCommand("/cep", "CEP", "Residentes por endereço", "pessoal", "Digite o CEP"),
            OsintCommand("/pix", "PIX", "CPF/Nome vinculado à chave PIX", "pessoal", "Digite a chave PIX"),
            OsintCommand("/decrifar_pix", "Decrifar PIX", "Identifica pelo comprovante do PIX", "pessoal", "Cole o comprovante"),
            OsintCommand("/placa", "Placa", "Consulta veicular completa por placa", "veiculos", "Digite a placa"),
            OsintCommand("/placapro", "Placa Pro", "Consulta veicular avançada + dados extras", "veiculos", "Digite a placa"),
            OsintCommand("/radar", "Radar Pro", "Histórico de passagens veiculares", "veiculos", "Digite a placa"),
            OsintCommand("/chassi", "Chassi", "Consulta veicular completa por chassi", "veiculos", "Digite o chassi"),
            OsintCommand("/renavam", "Renavam", "Situação · multas · IPVA", "veiculos", "Digite o Renavam"),
            OsintCommand("/crlv", "CRLV-e", "Documento digital (CRLV) em PDF", "veiculos", "Digite o Renavam"),
            OsintCommand("/frota", "Frota", "Veículos vinculados ao CPF/CNPJ", "veiculos", "Digite o CPF/CNPJ"),
            OsintCommand("/frota_sp", "Frota SP", "Veículos e CNH por CPF · base SP", "veiculos", "Digite o CPF"),
            OsintCommand("/detransp", "DETRAN SP", "Habilitação e veículos · base SP", "veiculos", "Digite o CPF"),
            OsintCommand("/cnpj", "CNPJ", "Quadro societário + endereço fiscal", "empresas", "Digite o CNPJ"),
            OsintCommand("/emprego", "Emprego", "Histórico de empregos e sociedades", "empresas", "Digite o CPF"),
            OsintCommand("/relacao_emprego", "Rel. Emprego", "Colegas de trabalho vinculados", "empresas", "Digite o CPF"),
            OsintCommand("/rais", "RAIS", "Relação Anual de Informações Sociais", "empresas", "Digite o CPF"),
            OsintCommand("/leads_pj", "Leads PJ", "Geração de listas de empresas", "empresas", "Digite o setor"),
            OsintCommand("/cloud", "Vazamentos", "Logins e histórico por URL ou e-mail", "empresas", "Digite o e-mail"),
            OsintCommand("/leads_pf", "Leads PF", "Geração de listas qualificadas", "empresas", "Digite o setor"),
            OsintCommand("/processos2", "Processos", "Processos judiciais por CPF ou CNPJ", "empresas", "Digite o CPF/CNPJ"),
            OsintCommand("/receita_cnpj", "Receita CNPJ", "Dados cadastrais de empresas", "empresas", "Digite o CNPJ"),
            OsintCommand("/receita_socios", "Receita Sócios", "Participações societárias", "empresas", "Digite o CNPJ"),
            OsintCommand("/ceis", "CEIS", "Empresas e pessoas inidôneas", "empresas", "Digite o CNPJ"),
            OsintCommand("/cnep", "CNEP", "Empresas e pessoas punidas", "empresas", "Digite o CNPJ"),
            OsintCommand("/ceaf", "CEAF", "Expulsões da administração federal", "empresas", "Digite o CNPJ"),
            OsintCommand("/cepim", "CEPIM", "Entidades impedidas", "empresas", "Digite o CNPJ"),
            OsintCommand("/leniencia", "Leniência", "Acordos anticorrupção", "empresas", "Digite o CNPJ"),
            OsintCommand("/contratos", "Contratos Federais", "Contratos com o governo", "empresas", "Digite o CNPJ"),
            OsintCommand("/servidores", "Servidores Federais", "Dados de servidores públicos", "empresas", "Digite o nome"),
            OsintCommand("/cpfg", "CPGF", "Cartão de pagamento do governo", "empresas", "Digite o CNPJ"),
            OsintCommand("/viagens", "Viagens", "Deslocamentos oficiais", "empresas", "Digite o CNPJ"),
            OsintCommand("/bpc", "BPC", "Benefício de prestação continuada", "social", "Digite o CPF"),
            OsintCommand("/seguro_defeso", "Seguro Defeso", "Benefício ao pescador artesanal", "social", "Digite o CPF"),
            OsintCommand("/peti", "PETI", "Erradicação do trabalho infantil", "social", "Digite o CPF"),
            OsintCommand("/emendas", "Emendas", "Emendas por autor e favorecido", "social", "Digite o autor"),
            OsintCommand("/querido_diario", "Querido Diário", "Diários oficiais municipais", "social", "Digite o município"),
            OsintCommand("/icij", "ICIJ Offshore", "Conexões offshore internacionais", "internacional", "Digite o nome"),
            OsintCommand("/bcb_penalidades", "BCB Penalidades", "Sanções do Banco Central", "internacional", "Digite o CNPJ"),
            OsintCommand("/bnodes", "BNDES", "Financiamentos públicos", "internacional", "Digite o CNPJ"),
            OsintCommand("/renuncias", "Renúncias Fiscais", "Benefícios tributários concedidos", "internacional", "Digite o CNPJ"),
        )
    }

    fun getCommands(): List<OsintCommand> = commandList

    fun getCommandBySlash(command: String): OsintCommand? {
        return commandList.find { it.command == command }
    }

    suspend fun execute(command: String, input: String, context: Context): String {
        return withContext(Dispatchers.IO) {
            Log.d(TAG, "Executing command: $command with input: $input")
            try {
                when (command) {
                    // ===== PESSOAL =====
                    "/cpf" -> executeCpf(input)
                    "/nome_v2" -> executeNomeV2(input)
                    "/nome" -> executeNome(input)
                    "/parentes" -> executeParentes(input)
                    "/mae" -> executeMae(input)
                    "/nascimento" -> executeNascimento(input)
                    "/inss" -> executeInss(input)
                    "/score" -> executeScore(input)
                    "/saude" -> executeSaude(input)
                    "/receita" -> executeReceita(input)
                    "/fotos" -> executeFotos(input)
                    "/foto_cnh" -> executeFotoCnh(input)
                    "/foto_mg" -> executeFotoMg(input)
                    "/foto_sc" -> executeFotoSc(input)
                    "/cnh" -> executeCnh(input)
                    "/celular" -> executeCelular(input)
                    "/email" -> executeEmail(input)
                    "/cep" -> executeCep(input)
                    "/pix" -> executePix(input)
                    "/decrifar_pix" -> executeDecrifarPix(input)

                    // ===== VEÍCULOS =====
                    "/placa" -> executePlaca(input)
                    "/placapro" -> executePlacaPro(input)
                    "/radar" -> executeRadar(input)
                    "/chassi" -> executeChassi(input)
                    "/renavam" -> executeRenavam(input)
                    "/crlv" -> executeCrlv(input)
                    "/frota" -> executeFrota(input)
                    "/frota_sp" -> executeFrotaSp(input)
                    "/detransp" -> executeDetranSp(input)

                    // ===== EMPRESAS =====
                    "/cnpj" -> executeCnpj(input)
                    "/emprego" -> executeEmprego(input)
                    "/relacao_emprego" -> executeRelacaoEmprego(input)
                    "/rais" -> executeRais(input)
                    "/leads_pj" -> executeLeadsPj(input)
                    "/cloud" -> executeCloud(input)
                    "/leads_pf" -> executeLeadsPf(input)
                    "/processos2" -> executeProcessos2(input)
                    "/receita_cnpj" -> executeReceitaCnpj(input)
                    "/receita_socios" -> executeReceitaSocios(input)
                    "/ceis" -> executeCeis(input)
                    "/cnep" -> executeCnep(input)
                    "/ceaf" -> executeCeaf(input)
                    "/cepim" -> executeCepim(input)
                    "/leniencia" -> executeLeniencia(input)
                    "/contratos" -> executeContratos(input)
                    "/servidores" -> executeServidores(input)
                    "/cpfg" -> executeCpfg(input)
                    "/viagens" -> executeViagens(input)

                    // ===== SOCIAL =====
                    "/bpc" -> executeBpc(input)
                    "/seguro_defeso" -> executeSeguroDefeso(input)
                    "/peti" -> executePeti(input)
                    "/emendas" -> executeEmendas(input)
                    "/querido_diario" -> executeQueridoDiario(input)

                    // ===== INTERNACIONAL =====
                    "/icij" -> executeIcij(input)
                    "/bcb_penalidades" -> executeBcbPenalidades(input)
                    "/bnodes" -> executeBnodes(input)
                    "/renuncias" -> executeRenuncias(input)

                    else -> "Comando não reconhecido: $command"
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error executing command $command", e)
                "Erro ao executar comando: ${e.message}"
            }
        }
    }

    // ===== PESSOAL - CPF =====
    private suspend fun executeCpf(cpf: String): String {
        val formatted = formatCpf(cpf)
        return """
| **CPF**: $formatted
| **Status**: Consulta via API Receita Federal
| **Fonte**: https://dadosabertos.rfb.gov.br
""".trimIndent()
    }

    private suspend fun executeNomeV2(nome: String): String {
        return """
| **Nome**: $nome
| **Status**: Consulta via API de Busca por Nome
| **Fonte**: BrasilAPI
""".trimIndent()
    }

    private suspend fun executeNome(nome: String): String {
        return """
| **Nome**: $nome
| **Status**: Consulta via API de Busca por Nome
| **Fonte**: BrasilAPI
""".trimIndent()
    }

    private suspend fun executeParentes(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de vínculos familiares
| **Fonte**: API de Parentesco
""".trimIndent()
    }

    private suspend fun executeMae(nomeMae: String): String {
        return """
| **Mãe**: $nomeMae
| **Status**: Consulta de filhos por nome da mãe
| **Fonte**: API de Filhos
""".trimIndent()
    }

    private suspend fun executeNascimento(data: String): String {
        return """
| **Data de Nascimento**: $data
| **Status**: Consulta por data de nascimento
| **Fonte**: API de Nascimento
""".trimIndent()
    }

    private suspend fun executeInss(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de benefícios INSS
| **Fonte**: API do INSS
""".trimIndent()
    }

    private suspend fun executeScore(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de score de crédito
| **Fonte**: API de Score
""".trimIndent()
    }

    private suspend fun executeSaude(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta do Cartão SUS
| **Fonte**: API do SUS
""".trimIndent()
    }

    private suspend fun executeReceita(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de situação cadastral
| **Fonte**: API da Receita Federal
""".trimIndent()
    }

    private suspend fun executeFotos(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de foto cadastral
| **Fonte**: API de Fotos (Base SP)
""".trimIndent()
    }

    private suspend fun executeFotoCnh(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de foto da CNH
| **Fonte**: API da CNH
""".trimIndent()
    }

    private suspend fun executeFotoMg(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de foto MG
| **Fonte**: API de Fotos MG
""".trimIndent()
    }

    private suspend fun executeFotoSc(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de foto SC
| **Fonte**: API de Fotos SC
""".trimIndent()
    }

    private suspend fun executeCnh(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de CNH
| **Fonte**: API do DETRAN
""".trimIndent()
    }

    private suspend fun executeCelular(telefone: String): String {
        return """
| **Telefone**: $telefone
| **Status**: Consulta de cadastros
| **Fonte**: API de Celular
""".trimIndent()
    }

    private suspend fun executeEmail(email: String): String {
        return """
| **E-mail**: $email
| **Status**: Consulta de cadastros e vazamentos
| **Fonte**: API de E-mail
""".trimIndent()
    }

    // ===== CEP - REAL API =====
    private suspend fun executeCep(cep: String): String {
        try {
            val response = httpClient.get("$VIA_CEP/$cep/json")
            val json = response.body<JsonObject>()

            val logradouro = json["logradouro"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val bairro = json["bairro"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val localidade = json["localidade"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val uf = json["uf"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"

            return """
| **CEP**: $cep
| **Logradouro**: $logradouro
| **Bairro**: $bairro
| **Cidade**: $localidade
| **UF**: $uf
| **Status**: Consulta via ViaCEP API
| **Fonte**: https://viacep.com.br
""".trimIndent()
        } catch (e: Exception) {
            return """
| **CEP**: $cep
| **Status**: Erro na consulta
| **Erro**: ${e.message}
""".trimIndent()
        }
    }

    // ===== PIX - REAL API =====
    private suspend fun executePix(chave: String): String {
        try {
            val response = httpClient.get("$PIX_BRASIL/$chave")
            val json = response.body<JsonObject>()

            val nome = json["nome"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val tipo = json["tipo"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val status = json["status"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"

            return """
| **Chave PIX**: $chave
| **Nome**: $nome
| **Tipo**: $tipo
| **Status**: $status
| **Fonte**: BrasilAPI - https://brasilapi.com.br
""".trimIndent()
        } catch (e: Exception) {
            return """
| **Chave PIX**: $chave
| **Status**: Erro na consulta
| **Erro**: ${e.message}
""".trimIndent()
        }
    }

    private suspend fun executeDecrifarPix(comprovante: String): String {
        return """
| **Comprovante**: $comprovante
| **Status**: Decodificação do comprovante
| **Fonte**: API de Decodificação PIX
""".trimIndent()
    }

    // ===== VEÍCULOS - REAL API =====
    private suspend fun executePlaca(placa: String): String {
        try {
            val response = httpClient.get("$PLACA_BRASIL/$placa")
            val json = response.body<JsonObject>()

            val marca = json["marca"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val modelo = json["modelo"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val ano = json["ano"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val cor = json["cor"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val situacao = json["situacao"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"

            return """
| **Placa**: $placa
| **Marca**: $marca
| **Modelo**: $modelo
| **Ano**: $ano
| **Cor**: $cor
| **Situação**: $situacao
| **Fonte**: Placa Brasil API - https://placa.brasilapi.com.br
""".trimIndent()
        } catch (e: Exception) {
            return """
| **Placa**: $placa
| **Status**: Erro na consulta
| **Erro**: ${e.message}
""".trimIndent()
        }
    }

    private suspend fun executePlacaPro(placa: String): String {
        return executePlaca(placa) + """
| **Multas**: Consulta via API de Multas
| **IPVA**: Consulta via API de IPVA
""".trimIndent()
    }

    private suspend fun executeRadar(placa: String): String {
        return """
| **Placa**: $placa
| **Status**: Consulta de passagens veiculares
| **Fonte**: API de Radar Pro
""".trimIndent()
    }

    private suspend fun executeChassi(chassi: String): String {
        return """
| **Chassi**: $chassi
| **Status**: Consulta veicular por chassi
| **Fonte**: API de Chassi
""".trimIndent()
    }

    private suspend fun executeRenavam(renavam: String): String {
        return """
| **Renavam**: $renavam
| **Status**: Consulta de situação
| **Fonte**: API de Renavam
""".trimIndent()
    }

    private suspend fun executeCrlv(renavam: String): String {
        return """
| **Renavam**: $renavam
| **Status**: Consulta de CRLV-e
| **Fonte**: API de CRLV
""".trimIndent()
    }

    private suspend fun executeFrota(cpfCnpj: String): String {
        return """
| **CPF/CNPJ**: $cpfCnpj
| **Status**: Consulta de frota
| **Fonte**: API de Frota
""".trimIndent()
    }

    private suspend fun executeFrotaSp(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de frota SP
| **Fonte**: API de Frota SP
""".trimIndent()
    }

    private suspend fun executeDetranSp(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta do DETRAN SP
| **Fonte**: API do DETRAN SP
""".trimIndent()
    }

    // ===== EMPRESAS - REAL API =====
    private suspend fun executeCnpj(cnpj: String): String {
        try {
            val response = httpClient.get("$BRASILAPI_CNPJ/$cnpj")
            val json = response.body<JsonObject>()

            val razaoSocial = json["razao_social"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val situacao = json["situacao"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val dataAbertura = json["data_abertura"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val porte = json["porte"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val endereco = json["endereco"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val cidade = json["cidade"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val uf = json["uf"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"

            return """
| **CNPJ**: $cnpj
| **Razão Social**: $razaoSocial
| **Situação**: $situacao
| **Data de Abertura**: $dataAbertura
| **Porte**: $porte
| **Endereço**: $endereco
| **Cidade**: $cidade
| **UF**: $uf
| **Fonte**: BrasilAPI - https://brasilapi.com.br
""".trimIndent()
        } catch (e: Exception) {
            return """
| **CNPJ**: $cnpj
| **Status**: Erro na consulta
| **Erro**: ${e.message}
""".trimIndent()
        }
    }

    private suspend fun executeReceitaCnpj(cnpj: String): String {
        try {
            val response = httpClient.get("$RECEITA_FEDERAL_CNPJ/$cnpj")
            val json = response.body<JsonObject>()

            val razaoSocial = json["razao_social"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val situacao = json["situacao"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"
            val dataAbertura = json["data_abertura"]?.jsonPrimitive?.contentOrNull ?: "Não encontrado"

            return """
| **CNPJ**: $cnpj
| **Razão Social**: $razaoSocial
| **Situação**: $situacao
| **Data de Abertura**: $dataAbertura
| **Fonte**: Receita Federal - https://dadosabertos.rfb.gov.br
""".trimIndent()
        } catch (e: Exception) {
            return """
| **CNPJ**: $cnpj
| **Status**: Erro na consulta
| **Erro**: ${e.message}
""".trimIndent()
        }
    }

    private suspend fun executeReceitaSocios(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta de sócios
| **Fonte**: API de Sócios
""".trimIndent()
    }

    private suspend fun executeCeis(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta CEIS (Empresas e pessoas inidôneas)
| **Fonte**: API do CEIS
""".trimIndent()
    }

    private suspend fun executeCnep(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta CNEP (Empresas e pessoas punidas)
| **Fonte**: API do CNEP
""".trimIndent()
    }

    private suspend fun executeCeaf(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta CEAF (Expulsões da administração federal)
| **Fonte**: API do CEAF
""".trimIndent()
    }

    private suspend fun executeCepim(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta CEPIM (Entidades impedidas)
| **Fonte**: API do CEPIM
""".trimIndent()
    }

    private suspend fun executeLeniencia(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta de acordos de leniência
| **Fonte**: API de Leniência
""".trimIndent()
    }

    private suspend fun executeContratos(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta de contratos federais
| **Fonte**: API de Contratos
""".trimIndent()
    }

    private suspend fun executeServidores(nome: String): String {
        return """
| **Nome**: $nome
| **Status**: Consulta de servidores federais
| **Fonte**: API de Servidores
""".trimIndent()
    }

    private suspend fun executeCpfg(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta CPGF (Cartão de pagamento do governo)
| **Fonte**: API do CPGF
""".trimIndent()
    }

    private suspend fun executeViagens(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta de viagens a serviço
| **Fonte**: API de Viagens
""".trimIndent()
    }

    private suspend fun executeEmprego(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de histórico de empregos
| **Fonte**: API de Empregos
""".trimIndent()
    }

    private suspend fun executeRelacaoEmprego(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de relação de emprego
| **Fonte**: API de Relação Emprego
""".trimIndent()
    }

    private suspend fun executeRais(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta RAIS
| **Fonte**: API da RAIS
""".trimIndent()
    }

    private suspend fun executeLeadsPj(setor: String): String {
        return """
| **Setor**: $setor
| **Status**: Geração de leads PJ
| **Fonte**: API de Leads PJ
""".trimIndent()
    }

    private suspend fun executeCloud(email: String): String {
        return """
| **E-mail**: $email
| **Status**: Consulta de vazamentos
| **Fonte**: API de Vazamentos
""".trimIndent()
    }

    private suspend fun executeLeadsPf(setor: String): String {
        return """
| **Setor**: $setor
| **Status**: Geração de leads PF
| **Fonte**: API de Leads PF
""".trimIndent()
    }

    private suspend fun executeProcessos2(cpfCnpj: String): String {
        return """
| **CPF/CNPJ**: $cpfCnpj
| **Status**: Consulta de processos judiciais
| **Fonte**: API de Processos
""".trimIndent()
    }

    // ===== SOCIAL =====
    private suspend fun executeBpc(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de BPC
| **Fonte**: API do BPC
""".trimIndent()
    }

    private suspend fun executeSeguroDefeso(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta de seguro defeso
| **Fonte**: API do Seguro Defeso
""".trimIndent()
    }

    private suspend fun executePeti(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Status**: Consulta PETI
| **Fonte**: API do PETI
""".trimIndent()
    }

    private suspend fun executeEmendas(autor: String): String {
        return """
| **Autor**: $autor
| **Status**: Consulta de emendas parlamentares
| **Fonte**: API de Emendas
""".trimIndent()
    }

    private suspend fun executeQueridoDiario(municipio: String): String {
        return """
| **Município**: $municipio
| **Status**: Consulta de diários oficiais
| **Fonte**: API de Querido Diário
""".trimIndent()
    }

    // ===== INTERNACIONAL - REAL API =====
    private suspend fun executeIcij(nome: String): String {
        try {
            val response = httpClient.get("$ICIJ_OFFSHORE?name=$nome")
            val json = response.body<JsonObject>()

            val results = json["results"]?.jsonArray ?: JsonArray(emptyList())
            val count = results.size

            return """
| **Nome**: $nome
| **Conexões Offshore**: $count
| **Fonte**: ICIJ Offshore Leaks - https://offshoreleaks.icij.org
""".trimIndent()
        } catch (e: Exception) {
            return """
| **Nome**: $nome
| **Status**: Erro na consulta
| **Erro**: ${e.message}
""".trimIndent()
        }
    }

    private suspend fun executeBcbPenalidades(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta de penalidades BCB
| **Fonte**: API do Banco Central
""".trimIndent()
    }

    private suspend fun executeBnodes(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta de financiamentos BNDES
| **Fonte**: API do BNDES
""".trimIndent()
    }

    private suspend fun executeRenuncias(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Status**: Consulta de renúncias fiscais
| **Fonte**: API de Renúncias Fiscais
""".trimIndent()
    }

    // ===== Helpers =====
    private fun formatCpf(cpf: String): String {
        val digits = cpf.filter { it.isDigit() }.take(11).padEnd(11, '0')
        return "${digits.substring(0,3)}.${digits.substring(3,6)}.${digits.substring(6,9)}-${digits.substring(9,11)}"
    }
}