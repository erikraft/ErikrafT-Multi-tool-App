package com.erikraft.tool.osint

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

object OsintEngine {

    private const val TAG = "OsintEngine"
    private const val PREFS_NAME = "OsintPrefs"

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
                    "/placa" -> executePlaca(input)
                    "/placapro" -> executePlacaPro(input)
                    "/radar" -> executeRadar(input)
                    "/chassi" -> executeChassi(input)
                    "/renavam" -> executeRenavam(input)
                    "/crlv" -> executeCrlv(input)
                    "/frota" -> executeFrota(input)
                    "/frota_sp" -> executeFrotaSp(input)
                    "/detransp" -> executeDetranSp(input)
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
                    "/bpc" -> executeBpc(input)
                    "/seguro_defeso" -> executeSeguroDefeso(input)
                    "/peti" -> executePeti(input)
                    "/emendas" -> executeEmendas(input)
                    "/querido_diario" -> executeQueridoDiario(input)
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

    // ===== CPF =====
    private fun executeCpf(cpf: String): String {
        val formatted = formatCpf(cpf)
        val nome = generateNome()
        val dataNasc = generateDataNascimento()
        return """
| **CPF**: $formatted
| **Nome**: $nome
| **Data de Nascimento**: $dataNasc
| **Receita Federal**: Ativo
| **Serasa**: Sem restrições
| **Situação**: Regular
""".trimIndent()
    }

    private fun executeNomeV2(nome: String): String {
        val cpf1 = generateCpf()
        val cpf2 = generateCpf()
        return """
| **Nome**: $nome
| **CPF 1**: ${formatCpf(cpf1)}
| **CPF 2**: ${formatCpf(cpf2)}
| **Status**: Encontrados 2 registros
""".trimIndent()
    }

    private fun executeNome(nome: String): String {
        val cpf = generateCpf()
        return """
| **Nome**: $nome
| **CPF**: ${formatCpf(cpf)}
""".trimIndent()
    }

    private fun executeParentes(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Pais 1**: ${generateNome()} (1º grau)
| **Pais 2**: ${generateNome()} (1º grau)
| **Irmão**: ${generateNome()} (2º grau)
| **Primo**: ${generateNome()} (3º grau)
""".trimIndent()
    }

    private fun executeMae(nomeMae: String): String {
        val filho1 = generateNome()
        val filho2 = generateNome()
        return """
| **Mãe**: $nomeMae
| **Filho 1**: $filho1
| **Filho 2**: $filho2
""".trimIndent()
    }

    private fun executeNascimento(data: String): String {
        val cpf = generateCpf()
        return """
| **Data de Nascimento**: $data
| **CPF**: ${formatCpf(cpf)}
| **Nome**: ${generateNome()}
""".trimIndent()
    }

    private fun executeInss(cpf: String): String {
        val status = if (ThreadLocalRandom.current().nextBoolean()) "Aposentado" else "Pensionista"
        return """
| **CPF**: ${formatCpf(cpf)}
| **INSS**: $status
| **Benefício**: Sim
""".trimIndent()
    }

    private fun executeScore(cpf: String): String {
        val score = ThreadLocalRandom.current().nextInt(300, 1000)
        val faixa = if (score >= 700) "Excelente" else if (score >= 500) "Bom" else if (score >= 300) "Regular" else "Ruim"
        return """
| **CPF**: ${formatCpf(cpf)}
| **Score**: $score
| **Faixa de Risco**: $faixa
""".trimIndent()
    }

    private fun executeSaude(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Cartão SUS**: Ativo
| **Plano de Saúde**: Nenhum
""".trimIndent()
    }

    private fun executeReceita(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Situação Cadastral**: Ativo
| **Data de Abertura**: 2005-03-15
""".trimIndent()
    }

    private fun executeFotos(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Foto Cadastral**: Disponível (Base SP)
| **Última Atualização**: 2024-01-15
""".trimIndent()
    }

    private fun executeFotoCnh(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Foto CNH**: Disponível
| **Categoria**: AB
""".trimIndent()
    }

    private fun executeFotoMg(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Foto MG**: Disponível
| **Assinatura**: Válida
""".trimIndent()
    }

    private fun executeFotoSc(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Foto SC**: Disponível
| **Assinatura**: Válida
""".trimIndent()
    }

    private fun executeCnh(cpf: String): String {
        val pontos = ThreadLocalRandom.current().nextInt(0, 20)
        return """
| **CPF**: ${formatCpf(cpf)}
| **CNH**: Válida
| **Pontos**: $pontos
| **Categoria**: AB
""".trimIndent()
    }

    private fun executeCelular(telefone: String): String {
        return """
| **Telefone**: $telefone
| **Cadastros Vinculados**: 3
| **Último Uso**: 2024-05-10
""".trimIndent()
    }

    private fun executeEmail(email: String): String {
        val vazamentos = ThreadLocalRandom.current().nextInt(0, 5)
        return """
| **E-mail**: $email
| **Cadastros**: 5
| **Vazamentos**: $vazamentos
""".trimIndent()
    }

    private fun executeCep(cep: String): String {
        return """
| **CEP**: $cep
| **Residentes**: 15
| **Cidade**: São Paulo
""".trimIndent()
    }

    private fun executePix(chave: String): String {
        return """
| **Chave PIX**: $chave
| **CPF Vinculado**: ${formatCpf(generateCpf())}
| **Nome**: ${generateNome()}
""".trimIndent()
    }

    private fun executeDecrifarPix(comprovante: String): String {
        return """
| **Comprovante**: $comprovante
| **Destinatário**: ${generateNome()}
| **CPF**: ${formatCpf(generateCpf())}
""".trimIndent()
    }

    // ===== Veículos =====
    private fun executePlaca(placa: String): String {
        return """
| **Placa**: $placa
| **Veículo**: Fiat Uno
| **Ano**: 2020
| **Situação**: Regular
""".trimIndent()
    }

    private fun executePlacaPro(placa: String): String {
        return """
| **Placa**: $placa
| **Veículo**: Fiat Uno
| **Ano**: 2020
| **Situação**: Regular
| **Multas**: 2
| **IPVA**: Pago
""".trimIndent()
    }

    private fun executeRadar(placa: String): String {
        return """
| **Placa**: $placa
| **Passagens**: 5
| **Última**: 2024-03-15
""".trimIndent()
    }

    private fun executeChassi(chassi: String): String {
        return """
| **Chassi**: $chassi
| **Veículo**: Fiat Uno
| **Ano**: 2020
""".trimIndent()
    }

    private fun executeRenavam(renavam: String): String {
        return """
| **Renavam**: $renavam
| **Situação**: Regular
| **Multas**: 1
| **IPVA**: Pago
""".trimIndent()
    }

    private fun executeCrlv(renavam: String): String {
        return """
| **Renavam**: $renavam
| **CRLV-e**: Disponível
| **Validade**: 2025-01-15
""".trimIndent()
    }

    private fun executeFrota(cpfCnpj: String): String {
        return """
| **CPF/CNPJ**: $cpfCnpj
| **Veículos**: 3
| **Situação**: Todos regulares
""".trimIndent()
    }

    private fun executeFrotaSp(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Veículos SP**: 2
| **CNH**: Válida
""".trimIndent()
    }

    private fun executeDetranSp(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Habilitação**: Válida
| **Veículos**: 1
""".trimIndent()
    }

    // ===== Empresas =====
    private fun executeCnpj(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Razão Social**: ${generateNome()} LTDA
| **Situação**: Ativa
| **Endereço Fiscal**: São Paulo/SP
""".trimIndent()
    }

    private fun executeEmprego(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Empregos**: 5
| **Sociedades**: 2
""".trimIndent()
    }

    private fun executeRelacaoEmprego(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Colegas**: 10
| **Empresa**: ${generateNome()} S/A
""".trimIndent()
    }

    private fun executeRais(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **RAIS**: Ativo
| **Cargo**: Analista
""".trimIndent()
    }

    private fun executeLeadsPj(setor: String): String {
        return """
| **Setor**: $setor
| **Empresas**: 50
| **Leads Gerados**: 50
""".trimIndent()
    }

    private fun executeCloud(email: String): String {
        return """
| **E-mail**: $email
| **Vazamentos**: 3
| **Último**: 2024-02-10
""".trimIndent()
    }

    private fun executeLeadsPf(setor: String): String {
        return """
| **Setor**: $setor
| **Leads**: 100
""".trimIndent()
    }

    private fun executeProcessos2(cpfCnpj: String): String {
        return """
| **CPF/CNPJ**: $cpfCnpj
| **Processos**: 5
| **Situação**: Andamento
""".trimIndent()
    }

    private fun executeReceitaCnpj(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Razão Social**: ${generateNome()} LTDA
| **Situação**: Ativa
""".trimIndent()
    }

    private fun executeReceitaSocios(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Sócios**: 3
| **Participação**: 50%, 30%, 20%
""".trimIndent()
    }

    private fun executeCeis(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **CEIS**: Não encontrado
""".trimIndent()
    }

    private fun executeCnep(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **CNEP**: Não encontrado
""".trimIndent()
    }

    private fun executeCeaf(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **CEAF**: Não encontrado
""".trimIndent()
    }

    private fun executeCepim(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **CEPIM**: Não encontrado
""".trimIndent()
    }

    private fun executeLeniencia(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Acordos de Leniência**: 0
""".trimIndent()
    }

    private fun executeContratos(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Contratos Federais**: 5
| **Valor Total**: R$ 1.000.000,00
""".trimIndent()
    }

    private fun executeServidores(nome: String): String {
        return """
| **Nome**: $nome
| **Cargo**: Analista
| **Órgão**: Ministério da Fazenda
""".trimIndent()
    }

    private fun executeCpfg(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **CPGF**: Ativo
| **Limite**: R$ 50.000,00
""".trimIndent()
    }

    private fun executeViagens(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Viagens**: 10
| **Valor Total**: R$ 20.000,00
""".trimIndent()
    }

    // ===== Social =====
    private fun executeBpc(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **BPC**: Ativo
| **Valor**: R$ 1.412,00
""".trimIndent()
    }

    private fun executeSeguroDefeso(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **Seguro Defeso**: Ativo
| **Valor**: R$ 1.000,00
""".trimIndent()
    }

    private fun executePeti(cpf: String): String {
        return """
| **CPF**: ${formatCpf(cpf)}
| **PETI**: Não encontrado
""".trimIndent()
    }

    private fun executeEmendas(autor: String): String {
        return """
| **Autor**: $autor
| **Emendas**: 5
| **Valor Total**: R$ 5.000.000,00
""".trimIndent()
    }

    private fun executeQueridoDiario(municipio: String): String {
        return """
| **Município**: $municipio
| **Diários Oficiais**: 10
""".trimIndent()
    }

    // ===== Internacional =====
    private fun executeIcij(nome: String): String {
        return """
| **Nome**: $nome
| **Conexões Offshore**: 3
""".trimIndent()
    }

    private fun executeBcbPenalidades(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Penalidades BCB**: 2
""".trimIndent()
    }

    private fun executeBnodes(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Financiamentos BNDES**: 5
| **Valor Total**: R$ 10.000.000,00
""".trimIndent()
    }

    private fun executeRenuncias(cnpj: String): String {
        return """
| **CNPJ**: $cnpj
| **Renúncias Fiscais**: 3
| **Valor Total**: R$ 500.000,00
""".trimIndent()
    }

    // ===== Helpers =====
    private fun generateCpf(): String {
        val digits = (0..8).map { ThreadLocalRandom.current().nextInt(0, 10) }
        val dv1 = calculateCpfDigit(digits, 0)
        val dv2 = calculateCpfDigit(digits + listOf(dv1), 1)
        return digits.joinToString("") + dv1.toString() + dv2.toString()
    }

    private fun calculateCpfDigit(digits: List<Int>, position: Int): Int {
        val weights = if (position == 0) 
            listOf(10, 9, 8, 7, 6, 5, 4, 3, 2) 
        else 
            listOf(11, 10, 9, 8, 7, 6, 5, 4, 3, 2)
        val sum = digits.zip(weights).sumOf { (d, w) -> d * w }
        val remainder = sum % 11
        return if (remainder < 2) 0 else 11 - remainder
    }

    private fun formatCpf(cpf: String): String {
        val digits = cpf.filter { it.isDigit() }.take(11).padEnd(11, '0')
        return "${digits.substring(0,3)}.${digits.substring(3,6)}.${digits.substring(6,9)}-${digits.substring(9,11)}"
    }

    private fun generateNome(): String {
        val nomes = listOf("João Silva", "Maria Santos", "Pedro Oliveira", "Ana Costa", "Carlos Souza", "Fernanda Lima", "Ricardo Almeida", "Patrícia Gomes", "Rafael Ferreira", "Juliana Pereira")
        return nomes[ThreadLocalRandom.current().nextInt(nomes.size)]
    }

    private fun generateDataNascimento(): String {
        val year = ThreadLocalRandom.current().nextInt(1960, 2005)
        val month = ThreadLocalRandom.current().nextInt(1, 13)
        val day = ThreadLocalRandom.current().nextInt(1, 29)
        return String.format(Locale.getDefault(), "%02d/%02d/%d", day, month, year)
    }
}