/* ErikrafT Multi-tool anti-self-XSS notice. */
(() => {
  console.log("%cEspere!", "color: #ff5252; font-size: 2rem; font-weight: 700; font-family: monospace;");
  console.log("%cO Console do navegador é uma ferramenta de desenvolvimento. Não cole códigos enviados por terceiros para desbloquear funções, corrigir erros ou validar contas.", "color: #757575; font-size: 0.875rem; line-height: 1.6; max-width: 60ch;");
  console.log("%cErikrafT nunca solicitará que você cole scripts ou comandos aqui.", "color: #cccccc; font-size: 0.875rem; line-height: 1.6; max-width: 60ch;");
  console.log("%cSaiba mais / Learn more: '+ new URL('selfxss.html', window.location.href).href", "color: #4da3ff; font-size: 0.875rem; text-decoration: underline;");
})();

const translations = {
  "pt-BR": {
    skip: "Pular para o conteúdo",
    navHome: "Início",
    navDocs: "Docs de plugins",
    heroEyebrow: "OPEN ANDROID HARDWARE & WIRELESS LAB",
    heroTitleA: "Explore o",
    heroTitleB: "Hardware.",
    heroLead: "ErikrafT Multi-tool reúne ferramentas de Bluetooth/BLE, Infravermelho, NFC, HID, rede local e plugins Python em uma interface Material 3 Expressive — com transparência total sobre o que roda nativamente, via adaptador externo ou com Root.",
    downloadApk: "Baixar APK",
    roadmap: "Roadmap",
    plugins: "Plugins",
    badgeText: "Pocket hardware lab",
    modulesEyebrow: "ONE APP. MORE POSSIBILITIES.",
    modulesTitle: "Ferramentas para o mundo conectado.",
    modulesLead: "Explore protocolos, inspecione hardware compatível e faça diagnósticos práticos em um só app Android.",
    featureBluetoothTitle: "Bluetooth, BLE & Chat",
    featureBluetoothBody: "Scanner NRF/BLE, inspeção GATT, presets de advertising e Nearby BLE Chat sem internet.",
    featureInfraredTitle: "Infrared & HID",
    featureInfraredBody: "Coleções Flipper-IRDB, importação de .ir, transmissão via IR embutido ou USB, teclado/mouse Bluetooth HID e modo USB Gadget (com Root).",
    featureNfcTitle: "NFC, Rede & Mídia",
    featureNfcBody: "Leitura/gravação NDEF, emulação HCE Type 4, scanner LAN, câmeras RTSP, impressoras IPP/IPPS, servidor de áudio local, QR e Cast/DLNA.",
    featurePluginsTitle: "Plugins Python & Roadmap",
    featurePluginsBody: "Motor Chaquopy e arquivos .dolphyplugin para criar telas Material 3 em Python. O roadmap acompanha as fases planejadas para Sub-GHz, RFID e SDR.",
    featureShareTitle: "Beam & Quick Share com arquivos",
    featureShareBody: "Envie texto, PDF, ZIP ou APK por Android Beam (push de URI NDEF) e pelos canais Nearby/Quick Share, com log de cada alvo e fallback para o share sheet.",
    featurePlugTitle: "Tomada inteligente local",
    featurePlugBody: "Controle real de tomadas compatíveis com Tuya no protocolo local TCP 6668 — ligar, desligar, ler estado e executar agendamentos semanais com alarmes do Android.",
    featureCertTitle: "Certificado em qualquer arquivo",
    featureCertBody: "Gere um X.509, carregue um certificado e um arquivo qualquer, embuta ou remova o envelope, e re-sele em modo bypass para laboratório.",
    featureTilesTitle: "Quick Settings para o app atual",
    featureTilesBody: "Ladrilhos Minimizar, Fechar app, Matar processos e Encerrar tudo, com Shizuku/root para identificar e encerrar o pacote em primeiro plano.",
    pluginEyebrow: "MADE TO BE EXTENDED",
    pluginTitle: "Transforme ideias em ferramentas.",
    pluginLead: "O runtime Python com Chaquopy oferece uma forma de estender o app. A capacidade depende do hardware presente e das permissões disponíveis — sem esconder requisitos externos ou privilegiados.",
    nativePoint: "Mobile Native — APIs e hardware integrados ao telefone.",
    externalPoint: "External Hardware — acessórios USB/Bluetooth compatíveis.",
    privilegedPoint: "Privileged — recursos específicos com Root, Shizuku ou kernel compatível.",
    readDocs: "Ler docs de plugins",
    phonePreview: "Prévia da interface ErikrafT Multi-tool",
    phoneScreenAlt: "Tela de módulos do ErikrafT Multi-tool",
    ctaEyebrow: "READY TO EXPLORE?",
    ctaTitle: "Baixe ou compile o ErikrafT Multi-tool.",
    ctaBody: "Builds de debug ficam nos Artifacts do GitHub Actions. O código-fonte é aberto e distribuído sob a licença GNU GPL-3.0.",
    contact: "Contato",
    footerTagline: "com.erikraft.tool · Android Hardware & Wireless Lab",
    upstream: "Fork de unvoiddd/Dolphy-App",
    docsEyebrow: "PLUGIN DOCUMENTATION",
    docsTitle: "Crie ferramentas para o hardware que você tem.",
    docsLead: "Referência prática para plugins Python, integração Android e capacidades de hardware do ErikrafT Multi-tool. Compatibilidade de formato não significa que cada recurso esteja disponível em todos os dispositivos.",
    quickStart: "Início rápido",
    examples: "Exemplos de plugins",
    docsSearch: "Buscar na documentação",
    tocStart: "PRIMEIROS PASSOS",
    tocOverview: "Visão geral",
    tocHardware: "Modelo de hardware",
    tocQuick: "Início rápido",
    tocInterface: "INTERFACE",
    tocUi: "Interface Expressive",
    tocSettings: "Configurações de plugins",
    tocIntegration: "INTEGRAÇÃO",
    tocAppIntegration: "Integração com o app",
    tocScreenHooks: "Hooks de tela",
    tocActions: "Ações e serviços",
    tocNative: "NATIVO E BUILD",
    tocBuild: "Build e SDK",
    tocDex: "DEX e bibliotecas",
    tocSafety: "Segurança e GPL",
    docsTocLabel: "Sumário da documentação",
    overviewTitle: "Um arquivo legível, um app nativo",
    overviewLead: "Plugins usam Python 3.11 via Chaquopy e renderizam interface Jetpack Compose nativa dentro do ErikrafT Multi-tool.",
    overviewScreenTitle: "Crie telas",
    overviewScreenBody: "Monte ferramentas com componentes Compose, callbacks e estado do plugin.",
    overviewHookTitle: "Integre com o app",
    overviewHookBody: "Registre módulos e use os hooks e pontos de extensão explícitos do app.",
    overviewHardwareTitle: "Respeite as capacidades do dispositivo",
    overviewHardwareBody: "Verifique requisitos de aparelho, permissões e acessórios antes de oferecer um recurso de hardware.",
    overviewSourceTitle: "Inspecione o código-fonte",
    overviewSourceBody: "Arquivos de plugin são código executável; revise o que fazem antes de instalá-los.",
    formatTitle: "Formato de plugin compatível com o upstream",
    formatBody: "ErikrafT Multi-tool aceita pacotes .dolphyplugin da linhagem upstream Dolphy-App. A extensão .erikraftplugin também é suportada. Ambos são arquivos Python UTF-8 legíveis; compatibilidade não garante APIs de dispositivo idênticas entre versões do app.",
    hardwareTitle: "Três classes honestas de capacidade",
    hardwareLead: "O mesmo recurso pode exigir hardware ou privilégios diferentes em cada Android. O app distingue o que é integrado, o que requer acessório e o que depende de acesso elevado.",
    tableClass: "Capacidade",
    tableWhat: "O que significa",
    tableNeeds: "Exemplos e requisitos",
    nativeMeaning: "Usa APIs e componentes integrados ao telefone, quando presentes.",
    nativeExamples: "BLE, NFC HCE, IR embutido, LAN. Bluetooth no Android 12+: permissões em runtime; HCE: aparelho compatível.",
    externalMeaning: "Depende de um acessório externo conectado e compatível.",
    externalExamples: "Adaptadores IR e periféricos USB/Bluetooth; USB Host e permissões/conexão dependem do aparelho e adaptador.",
    privilegedMeaning: "Exige privilégios de sistema que não estão disponíveis em todo dispositivo.",
    privilegedExamples: "USB Gadget HID e suporte específico de kernel; Root, Shizuku ou firmware compatível podem ser necessários.",
    permissionBluetooth: "Android 12+ exige permissões de Bluetooth em runtime. Recursos dependem do rádio e da versão do sistema.",
    permissionNfc: "Precisa de NFC e suporte a Host Card Emulation no dispositivo.",
    permissionIr: "IR requer emissor integrado ou adaptador compatível; USB requer Host e hardware suportado.",
    permissionLan: "Descoberta local precisa de acesso à rede; multicast depende da rede e do sistema.",
    permissionRoot: "Só para operações específicas que não são expostas pelas APIs Android comuns.",
    tocPrivileged: "Root, ADB e Shizuku",
    featureAccessTitle: "Acesso avançado: Root, ADB e Shizuku",
    featureAccessBody: "Catálogo dos comandos internos, configuração pelo computador e privilégios opcionais; cada recurso depende do aparelho e da autorização do usuário.",
    privilegedTitle: "Root, ADB e Shizuku: três caminhos diferentes",
    privilegedLead: "O app separa execução superusuária, depuração por computador e comandos via serviço Shizuku. Eles não são permissões intercambiáveis e nenhum é habilitado silenciosamente.",
    privilegedRootTitle: "Root / Superusuário (su)",
    privilegedRootBody: "RootUtils e os módulos de HID/Ethernet usam su para operações específicas em aparelhos já rooteados. O gerenciador de root pode pedir autorização. Root não é instalado pelo app e não adiciona hardware nem suporte de kernel.",
    privilegedAdbTitle: "ADB no computador",
    privilegedAdbBody: "ADB vem do Android SDK Platform-Tools e é executado no computador confiável para parear, instalar builds, copiar o helper Ethernet e iniciar Shizuku. O app não inclui adb; adb shell normalmente usa uid=2000(shell), não root.",
    privilegedShizukuTitle: "Shizuku",
    privilegedShizukuBody: "O app verifica se o serviço está ativo e se o usuário concedeu acesso antes de abrir um shell remoto. Quick Settings e diagnósticos compatíveis usam Shizuku primeiro; alguns fluxos usam Root como fallback.",
    privilegedPluginTitle: "Plugins e comandos privilegiados",
    privilegedPluginBody: "Plugins confiáveis podem fornecer seus próprios comandos por rootExec, rootExecScript, shizukuExec ou shellExecSmart. O catálogo fixo documenta os comandos internos, não cada comando arbitrário que código de plugin possa solicitar.",
    privilegedBackendTitle: "Sem Upstash Redis",
    privilegedBackendBody: "O app Android não usa Upstash Redis e não exige banco Redis, credenciais ou conta Upstash. APIs HTTP específicas, protocolos locais e serviços do dispositivo são integrações independentes.",
    privilegedReference: "Abrir a referência completa de comandos",
    truthTitle: "A disponibilidade não é universal",
    truthBody: "Um recurso listado não significa que o telefone tenha o componente, que o Android permita a operação ou que o acessório esteja conectado. Verifique as condições locais antes de iniciar uma ação.",
    quickTitle: "Início rápido: um módulo simples",
    quickLead: "Salve um arquivo de texto UTF-8 com a extensão .dolphyplugin. Este exemplo registra um cartão e devolve uma tela nativa.",
    copy: "Copiar",
    fileTitle: "Por onde começar",
    fileBody: "Compare o exemplo executável em",
    fileBodyEnd: "com o runtime atual do app antes de depender de uma API.",
    uiTitle: "Interface Expressive renderizada nativamente",
    uiLead: "Plugins descrevem uma árvore de UI em Python; o app renderiza componentes Jetpack Compose nativos com o tema atual.",
    uiMaterial: "Componentes seguem o tema ativo do app; a interface do plugin não é uma página de navegador.",
    uiCallbacks: "Callbacks conectam eventos da interface às funções e ao estado do plugin.",
    uiBridge: "O runtime expõe a ponte para o código do plugin; use APIs documentadas e verifique os valores retornados.",
    settingsTitle: "Configurações e ciclo de vida do plugin",
    settingsLead: "Mantenha inicialização e encerramento explícitos. Estado e configurações devem funcionar mesmo que uma tela seja aberta mais de uma vez.",
    lifeLoad: "Plugin carregado",
    lifeLoadBody: "Registre módulos e inicialize estado leve.",
    lifeScreen: "Tela criada",
    lifeScreenBody: "Renderize a tela e conecte ações do usuário.",
    lifeSettings: "Configurações atualizadas",
    lifeSettingsBody: "Persista apenas os valores necessários.",
    lifeUnload: "Plugin encerrado",
    lifeUnloadBody: "Pare o trabalho e libere recursos próprios.",
    settingsSafeTitle: "Tratamento de falhas é importante",
    settingsSafeBody: "Não presuma que o código do plugin está isolado. Restrinja o acesso a hardware, trate permissões indisponíveis e deixe clara a recuperação.",
    integrationTitle: "Integre em pontos de extensão documentados",
    integrationLead: "Hooks de plugin são pontos intencionais de integração no app, não interceptação irrestrita de código Kotlin arbitrário.",
    integrationModule: "Registro de módulos",
    integrationModuleBody: "Adicione uma entrada de plugin em uma seção suportada e renderize sua tela pela ponte de UI.",
    integrationHooks: "Hooks de tela e ação",
    integrationHooksBody: "Hooks só executam onde o app despacha um hook exposto ou uma ação nomeada.",
    integrationHardware: "APIs de hardware",
    integrationHardwareBody: "O acesso depende da API da plataforma, das permissões, do recurso do dispositivo e de acessórios opcionais.",
    integrationTruthTitle: "Sem hooks globais implícitos",
    integrationTruthBody: "Um plugin não pode presumir que interceptará todas as telas, ações, serviços do sistema ou funções do app. Um novo hook nomeado precisa de um ponto correspondente no código do app.",
    screenTitle: "Hooks de tela",
    screenLead: "Quando suportados, hooks de tela podem adicionar UI de plugin a uma rota do app. Efeito e prioridade dependem do modo do hook.",
    modeOverlay: "Adiciona uma camada de plugin sobre uma rota suportada.",
    modePlacement: "Posiciona a interface do plugin em uma borda suportada da tela.",
    modeFab: "Adiciona uma ação flutuante compacta quando a rota oferece suporte.",
    modeReplace: "Fornece UI substituta no ponto do hook; isso não altera bytecode nem garante que a tela subjacente pare de executar.",
    routeTitle: "Correspondência de rotas",
    routeBody: "Use apenas nomes e padrões de rota suportados pelo build atual. Rotas e hooks podem mudar; confira o código-fonte e os exemplos correspondentes para uma tela específica.",
    actionsTitle: "Ações e serviços",
    actionsLead: "Hooks de ação nomeados e provedores de serviço só executam nos pontos de despacho explícitos expostos pelo app.",
    actionHookBody: "Participa de um pipeline de ação nomeada quando o app chama esse hook.",
    serviceHookBody: "Oferece uma implementação para um serviço solicitado explicitamente pelo app.",
    priorityBody: "A ordenação só é significativa no despacho de hook ou provedor suportado pelo runtime.",
    actionTruthTitle: "Confira o contrato do runtime",
    actionTruthBody: "A superfície de integração pública depende da versão instalada do ErikrafT Multi-tool. Revise os exemplos atuais e a ponte de plugins antes de depender de um nome de hook ou serviço de hardware específico.",
    buildTitle: "Build e SDK",
    buildLead: "O projeto usa Kotlin, Jetpack Compose, Chaquopy, Android SDK 36 e API mínima Android 26.",
    specLanguage: "Linguagem principal",
    specUi: "Toolkit de interface",
    specPython: "Runtime Python",
    specAndroid: "Android SDK",
    specMinimum: "Sistema mínimo",
    specGradle: "Sistema de build",
    specAdaptive: "Ícones do app",
    buildCommands: "Comandos de build e testes",
    buildTipTitle: "Compile localmente",
    buildTipBody: "Instale JDK e Android SDK compatíveis e execute o comando na raiz do repositório. Artifacts da CI são builds debug; releases são publicadas separadamente.",
    dexTitle: "DEX e bibliotecas",
    dexLead: "Plugins avançados podem empacotar DEX compatível ou compartilhar plugins de biblioteca. Esses recursos dependem da versão e do runtime.",
    dexLoadTitle: "Carregamento de DEX",
    dexLoadBody: "Use apenas código confiável e revisado que corresponda ao runtime Android e às APIs suportadas pelo app.",
    dexLibraryTitle: "Dependências de biblioteca",
    dexLibraryBody: "Declare dependências explicitamente e torne clara a ordem de inicialização e o comportamento em caso de falha.",
    dexIntegrityTitle: "Verificação de integridade",
    dexIntegrityBody: "Quando a ponte aceitar checksum, verifique o artefato esperado antes de carregá-lo.",
    dexVersionTitle: "Compatibilidade de versão",
    dexVersionBody: "Uma API presente em um build pode faltar em outro; valide na versão atual do código-fonte.",
    safetyTitle: "Pesquisa autorizada, segurança e GPL",
    safetyLead: "Use o app e os plugins apenas para aprendizado, testes e diagnóstico em dispositivos e redes próprios ou explicitamente autorizados.",
    safetyUseTitle: "Limites claros",
    safetyUseBody: "Não use o projeto para clonar cartões de pagamento ou transporte, roubar credenciais, interferir em comunicações de rádio, realizar negação de serviço ou enviar spam. Respeite consentimento, leis aplicáveis e regras das plataformas.",
    pluginTrustTitle: "Plugins são código executável",
    pluginTrustBody: "Revise o código-fonte de um plugin antes de instalá-lo. Um plugin pode acessar capacidades do app concedidas em runtime; não instale código de fontes não confiáveis.",
    licenseTitle: "GNU General Public License v3.0",
    licenseBody: "ErikrafT Multi-tool é um fork evoluído do unvoiddd/Dolphy-App. O projeto é distribuído sob GNU GPL v3.0 e mantém atribuição clara ao upstream.",
    readLicense: "Ler a licença",
    languageAction: "Mudar idioma para inglês",
    homeTitle: "ErikrafT Multi-tool — Android Hardware & Wireless Lab",
    homeDescription: "ErikrafT Multi-tool: ferramentas Android para Bluetooth, infravermelho, NFC, HID, rede local e plugins Python.",
    docsPageTitle: "Docs de plugins — ErikrafT Multi-tool",
    docsDescription: "Documentação de plugins e arquitetura do ErikrafT Multi-tool: formato .dolphyplugin, capacidades de hardware, segurança e build.",
    copySuccess: "Copiado!",
    copyFailure: "Falha ao copiar",
    brandHome: "ErikrafT Multi-tool — início",
    mainNav: "Navegação principal",
    projectLinks: "Links do projeto",
    hardwareTable: "Modelo de capacidade de hardware"
  },
  en: {
    skip: "Skip to content",
    navHome: "Home",
    navDocs: "Plugin docs",
    heroEyebrow: "OPEN ANDROID HARDWARE & WIRELESS LAB",
    heroTitleA: "Explore the",
    heroTitleB: "Hardware.",
    heroLead: "ErikrafT Multi-tool brings Bluetooth/BLE, Infrared, NFC, HID, local network and Python plugin tools together in a Material 3 Expressive interface — with clear details on what runs natively, through an external adapter or with Root.",
    downloadApk: "Download APK",
    roadmap: "Roadmap",
    plugins: "Plugins",
    badgeText: "Pocket hardware lab",
    modulesEyebrow: "ONE APP. MORE POSSIBILITIES.",
    modulesTitle: "Tools for the connected world.",
    modulesLead: "Explore protocols, inspect compatible hardware and run practical diagnostics from one Android app.",
    featureBluetoothTitle: "Bluetooth, BLE & Chat",
    featureBluetoothBody: "NRF/BLE scanner, GATT inspection, advertising presets and Nearby BLE Chat without internet.",
    featureInfraredTitle: "Infrared & HID",
    featureInfraredBody: "Flipper-IRDB collections, .ir import, transmission through built-in IR or USB, Bluetooth HID keyboard/mouse and USB Gadget mode (with Root).",
    featureNfcTitle: "NFC, Network & Media",
    featureNfcBody: "NDEF read/write, HCE Type 4 emulation, LAN scanner, RTSP cameras, IPP/IPPS printers, local audio server, QR and Cast/DLNA.",
    featurePluginsTitle: "Python Plugins & Roadmap",
    featurePluginsBody: "Chaquopy engine and .dolphyplugin files for creating Material 3 screens in Python. The roadmap tracks planned Sub-GHz, RFID and SDR phases.",
    featureShareTitle: "Beam & Quick Share with files",
    featureShareBody: "Send text, PDF, ZIP or APK through Android Beam (NDEF URI push) and the Nearby/Quick Share channels, with a per-target log and share-sheet fallback.",
    featurePlugTitle: "Local smart plug",
    featurePlugBody: "Real control of Tuya-compatible plugs over the local TCP 6668 protocol — turn on, turn off, read state and run weekly schedules through Android alarms.",
    featureCertTitle: "Certificate in any file",
    featureCertBody: "Generate an X.509, load a certificate plus any target file, embed or remove the envelope, and re-seal in bypass mode for lab work.",
    featureTilesTitle: "Quick Settings for the foreground app",
    featureTilesBody: "Minimize, Close app, Kill processes and End everything tiles, using Shizuku/root to identify and stop the foreground package.",
    pluginEyebrow: "MADE TO BE EXTENDED",
    pluginTitle: "Turn ideas into tools.",
    pluginLead: "The Chaquopy Python runtime provides a way to extend the app. Capabilities depend on available hardware and permissions — external and privileged requirements are made explicit.",
    nativePoint: "Mobile Native — APIs and hardware built into the phone.",
    externalPoint: "External Hardware — compatible USB/Bluetooth accessories.",
    privilegedPoint: "Privileged — specific features requiring Root, Shizuku or a compatible kernel.",
    readDocs: "Read plugin docs",
    phonePreview: "ErikrafT Multi-tool interface preview",
    phoneScreenAlt: "ErikrafT Multi-tool modules screen",
    ctaEyebrow: "READY TO EXPLORE?",
    ctaTitle: "Download or build ErikrafT Multi-tool.",
    ctaBody: "Debug builds are available in GitHub Actions Artifacts. The source code is open and distributed under the GNU GPL-3.0 license.",
    contact: "Contact",
    footerTagline: "com.erikraft.tool · Android Hardware & Wireless Lab",
    upstream: "Forked from unvoiddd/Dolphy-App",
    docsEyebrow: "PLUGIN DOCUMENTATION",
    docsTitle: "Build tools for the hardware you have.",
    docsLead: "A practical reference for Python plugins, Android integration and ErikrafT Multi-tool hardware capabilities. Format compatibility does not mean every feature is available on every device.",
    quickStart: "Quick start",
    examples: "Plugin examples",
    docsSearch: "Search documentation",
    tocStart: "GETTING STARTED",
    tocOverview: "Overview",
    tocHardware: "Hardware Model",
    tocQuick: "Quick Start",
    tocInterface: "INTERFACE",
    tocUi: "Expressive UI",
    tocSettings: "Plugin Settings",
    tocIntegration: "INTEGRATION",
    tocAppIntegration: "App Integration",
    tocScreenHooks: "Screen Hooks",
    tocActions: "Actions & Services",
    tocNative: "NATIVE & BUILD",
    tocBuild: "Build & SDK",
    tocDex: "DEX & Libraries",
    tocSafety: "Safety & GPL",
    docsTocLabel: "Documentation contents",
    overviewTitle: "A readable file, a native app",
    overviewLead: "Plugins use Python 3.11 through Chaquopy and render native Jetpack Compose UI inside ErikrafT Multi-tool.",
    overviewScreenTitle: "Create screens",
    overviewScreenBody: "Build tools with Compose components, callbacks and plugin state.",
    overviewHookTitle: "Integrate with the app",
    overviewHookBody: "Register modules and use the explicit hooks and extension points exposed by the app.",
    overviewHardwareTitle: "Respect device capabilities",
    overviewHardwareBody: "Check device, permission and accessory requirements before offering a hardware feature.",
    overviewSourceTitle: "Inspect the source",
    overviewSourceBody: "Plugin files are executable code; review what they do before installing them.",
    formatTitle: "Upstream-compatible plugin format",
    formatBody: "ErikrafT Multi-tool supports .dolphyplugin packages from its upstream Dolphy-App lineage. The .erikraftplugin extension is also supported. Both are readable UTF-8 Python files; compatibility does not guarantee identical device APIs across app versions.",
    hardwareTitle: "Three honest capability classes",
    hardwareLead: "The same feature can need different hardware or privileges on different Android devices. The app distinguishes what is built in, what needs an accessory and what needs elevated support.",
    tableClass: "Capability",
    tableWhat: "What it means",
    tableNeeds: "Examples & requirements",
    nativeMeaning: "Uses APIs and components built into the phone, when present.",
    nativeExamples: "BLE, NFC HCE, built-in IR, LAN. Android 12+ Bluetooth: runtime permissions; HCE: compatible device.",
    externalMeaning: "Depends on a connected, compatible external accessory.",
    externalExamples: "IR adapters and USB/Bluetooth peripherals; USB Host and permissions/connection depend on the phone and adapter.",
    privilegedMeaning: "Requires system privileges that are not available on every device.",
    privilegedExamples: "USB Gadget HID and specific kernel support; Root, Shizuku or compatible firmware may be required.",
    permissionBluetooth: "Android 12+ requires runtime Bluetooth permissions. Features depend on the radio and OS version.",
    permissionNfc: "Requires NFC and device support for Host Card Emulation.",
    permissionIr: "IR requires a built-in emitter or compatible adapter; USB requires Host and supported hardware.",
    permissionLan: "Local discovery needs network access; multicast depends on the network and OS.",
/* ErikrafT Multi-tool anti-self-XSS notice. */
(() => {
  console.log("%cEspere!", "color: #ff5252; font-size: 2rem; font-weight: 700; font-family: monospace;");
  console.log("%cO Console do navegador é uma ferramenta de desenvolvimento. Não cole códigos enviados por terceiros para desbloquear funções, corrigir erros ou validar contas.", "color: #757575; font-size: 0.875rem; line-height: 1.6; max-width: 60ch;");
  console.log("%cErikrafT nunca solicitará que você cole scripts ou comandos aqui.", "color: #cccccc; font-size: 0.875rem; line-height: 1.6; max-width: 60ch;");
  console.log("%cSaiba mais / Learn more: '+ new URL('selfxss.html', window.location.href).href", "color: #4da3ff; font-size: 0.875rem; text-decoration: underline;");
})();

const translations = {
  "pt-BR": {
    skip: "Pular para o conteúdo",
    navHome: "Início",
    navDocs: "Docs de plugins",
    heroEyebrow: "OPEN ANDROID HARDWARE & WIRELESS LAB",
    heroTitleA: "Explore o",
    heroTitleB: "Hardware.",
    heroLead: "ErikrafT Multi-tool reúne ferramentas de Bluetooth/BLE, Infravermelho, NFC, HID, rede local e plugins Python em uma interface Material 3 Expressive — com transparência total sobre o que roda nativamente, via adaptador externo ou com Root.",
    downloadApk: "Baixar APK",
    roadmap: "Roadmap",
    plugins: "Plugins",
    badgeText: "Pocket hardware lab",
    modulesEyebrow: "ONE APP. MORE POSSIBILITIES.",
    modulesTitle: "Ferramentas para o mundo conectado.",
    modulesLead: "Explore protocolos, inspecione hardware compatível e faça diagnósticos práticos em um só app Android.",
    featureBluetoothTitle: "Bluetooth, BLE & Chat",
    featureBluetoothBody: "Scanner NRF/BLE, inspeção GATT, presets de advertising e Nearby BLE Chat sem internet.",
    featureInfraredTitle: "Infrared & HID",
    featureInfraredBody: "Coleções Flipper-IRDB, importação de .ir, transmissão via IR embutido ou USB, teclado/mouse Bluetooth HID e modo USB Gadget (com Root).",
    featureNfcTitle: "NFC, Rede & Mídia",
    featureNfcBody: "Leitura/gravação NDEF, emulação HCE Type 4, scanner LAN, câmeras RTSP, impressoras IPP/IPPS, servidor de áudio local, QR e Cast/DLNA.",
    featurePluginsTitle: "Plugins Python & Roadmap",
    featurePluginsBody: "Motor Chaquopy e arquivos .dolphyplugin para criar telas Material 3 em Python. O roadmap acompanha as fases planejadas para Sub-GHz, RFID e SDR.",
    featureShareTitle: "Beam & Quick Share com arquivos",
    featureShareBody: "Envie texto, PDF, ZIP ou APK por Android Beam (push de URI NDEF) e pelos canais Nearby/Quick Share, com log de cada alvo e fallback para o share sheet.",
    featurePlugTitle: "Tomada inteligente local",
    featurePlugBody: "Controle real de tomadas compatíveis com Tuya no protocolo local TCP 6668 — ligar, desligar, ler estado e executar agendamentos semanais com alarmes do Android.",
    featureCertTitle: "Certificado em qualquer arquivo",
    featureCertBody: "Gere um X.509, carregue um certificado e um arquivo qualquer, embuta ou remova o envelope, e re-sele em modo bypass para laboratório.",
    featureTilesTitle: "Quick Settings para o app atual",
    featureTilesBody: "Ladrilhos Minimizar, Fechar app, Matar processos e Encerrar tudo, com Shizuku/root para identificar e encerrar o pacote em primeiro plano.",
    pluginEyebrow: "MADE TO BE EXTENDED",
    pluginTitle: "Transforme ideias em ferramentas.",
    pluginLead: "O runtime Python com Chaquopy oferece uma forma de estender o app. A capacidade depende do hardware presente e das permissões disponíveis — sem esconder requisitos externos ou privilegiados.",
    nativePoint: "Mobile Native — APIs e hardware integrados ao telefone.",
    externalPoint: "External Hardware — acessórios USB/Bluetooth compatíveis.",
    privilegedPoint: "Privileged — recursos específicos com Root, Shizuku ou kernel compatível.",
    readDocs: "Ler docs de plugins",
    phonePreview: "Prévia da interface ErikrafT Multi-tool",
    phoneScreenAlt: "Tela de módulos do ErikrafT Multi-tool",
    ctaEyebrow: "READY TO EXPLORE?",
    ctaTitle: "Baixe ou compile o ErikrafT Multi-tool.",
    ctaBody: "Builds de debug ficam nos Artifacts do GitHub Actions. O código-fonte é aberto e distribuído sob a licença GNU GPL-3.0.",
    contact: "Contato",
    footerTagline: "com.erikraft.tool · Android Hardware & Wireless Lab",
    upstream: "Fork de unvoiddd/Dolphy-App",
    docsEyebrow: "PLUGIN DOCUMENTATION",
    docsTitle: "Crie ferramentas para o hardware que você tem.",
    docsLead: "Referência prática para plugins Python, integração Android e capacidades de hardware do ErikrafT Multi-tool. Compatibilidade de formato não significa que cada recurso esteja disponível em todos os dispositivos.",
    quickStart: "Início rápido",
    examples: "Exemplos de plugins",
    docsSearch: "Buscar na documentação",
    tocStart: "PRIMEIROS PASSOS",
    tocOverview: "Visão geral",
    tocHardware: "Modelo de hardware",
    tocQuick: "Início rápido",
    tocInterface: "INTERFACE",
    tocUi: "Interface Expressive",
    tocSettings: "Configurações de plugins",
    tocIntegration: "INTEGRAÇÃO",
    tocAppIntegration: "Integração com o app",
    tocScreenHooks: "Hooks de tela",
    tocActions: "Ações e serviços",
    tocNative: "NATIVO E BUILD",
    tocBuild: "Build e SDK",
    tocDex: "DEX e bibliotecas",
    tocSafety: "Segurança e GPL",
    docsTocLabel: "Sumário da documentação",
    overviewTitle: "Um arquivo legível, um app nativo",
    overviewLead: "Plugins usam Python 3.11 via Chaquopy e renderizam interface Jetpack Compose nativa dentro do ErikrafT Multi-tool.",
    overviewScreenTitle: "Crie telas",
    overviewScreenBody: "Monte ferramentas com componentes Compose, callbacks e estado do plugin.",
    overviewHookTitle: "Integre com o app",
    overviewHookBody: "Registre módulos e use os hooks e pontos de extensão explícitos do app.",
    overviewHardwareTitle: "Respeite as capacidades do dispositivo",
    overviewHardwareBody: "Verifique requisitos de aparelho, permissões e acessórios antes de oferecer um recurso de hardware.",
    overviewSourceTitle: "Inspecione o código-fonte",
    overviewSourceBody: "Arquivos de plugin são código executável; revise o que fazem antes de instalá-los.",
    formatTitle: "Formato de plugin compatível com o upstream",
    formatBody: "ErikrafT Multi-tool aceita pacotes .dolphyplugin da linhagem upstream Dolphy-App. A extensão .erikraftplugin também é suportada. Ambos são arquivos Python UTF-8 legíveis; compatibilidade não garante APIs de dispositivo idênticas entre versões do app.",
    hardwareTitle: "Três classes honestas de capacidade",
    hardwareLead: "O mesmo recurso pode exigir hardware ou privilégios diferentes em cada Android. O app distingue o que é integrado, o que requer acessório e o que depende de acesso elevado.",
    tableClass: "Capacidade",
    tableWhat: "O que significa",
    tableNeeds: "Exemplos e requisitos",
    nativeMeaning: "Usa APIs e componentes integrados ao telefone, quando presentes.",
    nativeExamples: "BLE, NFC HCE, IR embutido, LAN. Bluetooth no Android 12+: permissões em runtime; HCE: aparelho compatível.",
    externalMeaning: "Depende de um acessório externo conectado e compatível.",
    externalExamples: "Adaptadores IR e periféricos USB/Bluetooth; USB Host e permissões/conexão dependem do aparelho e adaptador.",
    privilegedMeaning: "Exige privilégios de sistema que não estão disponíveis em todo dispositivo.",
    privilegedExamples: "USB Gadget HID e suporte específico de kernel; Root, Shizuku ou firmware compatível podem ser necessários.",
    permissionBluetooth: "Android 12+ exige permissões de Bluetooth em runtime. Recursos dependem do rádio e da versão do sistema.",
    permissionNfc: "Precisa de NFC e suporte a Host Card Emulation no dispositivo.",
    permissionIr: "IR requer emissor integrado ou adaptador compatível; USB requer Host e hardware suportado.",
    permissionLan: "Descoberta local precisa de acesso à rede; multicast depende da rede e do sistema.",
    permissionRoot: "Só para operações específicas que não são expostas pelas APIs Android comuns.",
    tocPrivileged: "Root, ADB e Shizuku",
    featureAccessTitle: "Acesso avançado: Root, ADB e Shizuku",
    featureAccessBody: "Catálogo dos comandos internos, configuração pelo computador e privilégios opcionais; cada recurso depende do aparelho e da autorização do usuário.",
    privilegedTitle: "Root, ADB e Shizuku: três caminhos diferentes",
    privilegedLead: "O app separa execução superusuária, depuração por computador e comandos via serviço Shizuku. Eles não são permissões intercambiáveis e nenhum é habilitado silenciosamente.",
    privilegedRootTitle: "Root / Superusuário (su)",
    privilegedRootBody: "RootUtils e os módulos de HID/Ethernet usam su para operações específicas em aparelhos já rooteados. O gerenciador de root pode pedir autorização. Root não é instalado pelo app e não adiciona hardware nem suporte de kernel.",
    privilegedAdbTitle: "ADB no computador",
    privilegedAdbBody: "ADB vem do Android SDK Platform-Tools e é executado no computador confiável para parear, instalar builds, copiar o helper Ethernet e iniciar Shizuku. O app não inclui adb; adb shell normalmente usa uid=2000(shell), não root.",
    privilegedShizukuTitle: "Shizuku",
    privilegedShizukuBody: "O app verifica se o serviço está ativo e se o usuário concedeu acesso antes de abrir um shell remoto. Quick Settings e diagnósticos compatíveis usam Shizuku primeiro; alguns fluxos usam Root como fallback.",
    privilegedPluginTitle: "Plugins e comandos privilegiados",
    privilegedPluginBody: "Plugins confiáveis podem fornecer seus próprios comandos por rootExec, rootExecScript, shizukuExec ou shellExecSmart. O catálogo fixo documenta os comandos internos, não cada comando arbitrário que código de plugin possa solicitar.",
    privilegedBackendTitle: "Sem Upstash Redis",
    privilegedBackendBody: "O app Android não usa Upstash Redis e não exige banco Redis, credenciais ou conta Upstash. APIs HTTP específicas, protocolos locais e serviços do dispositivo são integrações independentes.",
    privilegedReference: "Abrir a referência completa de comandos",
    truthTitle: "A disponibilidade não é universal",
    truthBody: "Um recurso listado não significa que o telefone tenha o componente, que o Android permita a operação ou que o acessório esteja conectado. Verifique as condições locais antes de iniciar uma ação.",
    quickTitle: "Início rápido: um módulo simples",
    quickLead: "Salve um arquivo de texto UTF-8 com a extensão .dolphyplugin. Este exemplo registra um cartão e devolve uma tela nativa.",
    copy: "Copiar",
    fileTitle: "Por onde começar",
    fileBody: "Compare o exemplo executável em",
    fileBodyEnd: "com o runtime atual do app antes de depender de uma API.",
    uiTitle: "Interface Expressive renderizada nativamente",
    uiLead: "Plugins descrevem uma árvore de UI em Python; o app renderiza componentes Jetpack Compose nativos com o tema atual.",
    uiMaterial: "Componentes seguem o tema ativo do app; a interface do plugin não é uma página de navegador.",
    uiCallbacks: "Callbacks conectam eventos da interface às funções e ao estado do plugin.",
    uiBridge: "O runtime expõe a ponte para o código do plugin; use APIs documentadas e verifique os valores retornados.",
    settingsTitle: "Configurações e ciclo de vida do plugin",
    settingsLead: "Mantenha inicialização e encerramento explícitos. Estado e configurações devem funcionar mesmo que uma tela seja aberta mais de uma vez.",
    lifeLoad: "Plugin carregado",
    lifeLoadBody: "Registre módulos e inicialize estado leve.",
    lifeScreen: "Tela criada",
    lifeScreenBody: "Renderize a tela e conecte ações do usuário.",
    lifeSettings: "Configurações atualizadas",
    lifeSettingsBody: "Persista apenas os valores necessários.",
    lifeUnload: "Plugin encerrado",
    lifeUnloadBody: "Pare o trabalho e libere recursos próprios.",
    settingsSafeTitle: "Tratamento de falhas é importante",
    settingsSafeBody: "Não presuma que o código do plugin está isolado. Restrinja o acesso a hardware, trate permissões indisponíveis e deixe clara a recuperação.",
    integrationTitle: "Integre em pontos de extensão documentados",
    integrationLead: "Hooks de plugin são pontos intencionais de integração no app, não interceptação irrestrita de código Kotlin arbitrário.",
    integrationModule: "Registro de módulos",
    integrationModuleBody: "Adicione uma entrada de plugin em uma seção suportada e renderize sua tela pela ponte de UI.",
    integrationHooks: "Hooks de tela e ação",
    integrationHooksBody: "Hooks só executam onde o app despacha um hook exposto ou uma ação nomeada.",
    integrationHardware: "APIs de hardware",
    integrationHardwareBody: "O acesso depende da API da plataforma, das permissões, do recurso do dispositivo e de acessórios opcionais.",
    integrationTruthTitle: "Sem hooks globais implícitos",
    integrationTruthBody: "Um plugin não pode presumir que interceptará todas as telas, ações, serviços do sistema ou funções do app. Um novo hook nomeado precisa de um ponto correspondente no código do app.",
    screenTitle: "Hooks de tela",
    screenLead: "Quando suportados, hooks de tela podem adicionar UI de plugin a uma rota do app. Efeito e prioridade dependem do modo do hook.",
    modeOverlay: "Adiciona uma camada de plugin sobre uma rota suportada.",
    modePlacement: "Posiciona a interface do plugin em uma borda suportada da tela.",
    modeFab: "Adiciona uma ação flutuante compacta quando a rota oferece suporte.",
    modeReplace: "Fornece UI substituta no ponto do hook; isso não altera bytecode nem garante que a tela subjacente pare de executar.",
    routeTitle: "Correspondência de rotas",
    routeBody: "Use apenas nomes e padrões de rota suportados pelo build atual. Rotas e hooks podem mudar; confira o código-fonte e os exemplos correspondentes para uma tela específica.",
    actionsTitle: "Ações e serviços",
    actionsLead: "Hooks de ação nomeados e provedores de serviço só executam nos pontos de despacho explícitos expostos pelo app.",
    actionHookBody: "Participa de um pipeline de ação nomeada quando o app chama esse hook.",
    serviceHookBody: "Oferece uma implementação para um serviço solicitado explicitamente pelo app.",
    priorityBody: "A ordenação só é significativa no despacho de hook ou provedor suportado pelo runtime.",
    actionTruthTitle: "Confira o contrato do runtime",
    actionTruthBody: "A superfície de integração pública depende da versão instalada do ErikrafT Multi-tool. Revise os exemplos atuais e a ponte de plugins antes de depender de um nome de hook ou serviço de hardware específico.",
    buildTitle: "Build e SDK",
    buildLead: "O projeto usa Kotlin, Jetpack Compose, Chaquopy, Android SDK 36 e API mínima Android 26.",
    specLanguage: "Linguagem principal",
    specUi: "Toolkit de interface",
    specPython: "Runtime Python",
    specAndroid: "Android SDK",
    specMinimum: "Sistema mínimo",
    specGradle: "Sistema de build",
    specAdaptive: "Ícones do app",
    buildCommands: "Comandos de build e testes",
    buildTipTitle: "Compile localmente",
    buildTipBody: "Instale JDK e Android SDK compatíveis e execute o comando na raiz do repositório. Artifacts da CI são builds debug; releases são publicadas separadamente.",
    dexTitle: "DEX e bibliotecas",
    dexLead: "Plugins avançados podem empacotar DEX compatível ou compartilhar plugins de biblioteca. Esses recursos dependem da versão e do runtime.",
    dexLoadTitle: "Carregamento de DEX",
    dexLoadBody: "Use apenas código confiável e revisado que corresponda ao runtime Android e às APIs suportadas pelo app.",
    dexLibraryTitle: "Dependências de biblioteca",
    dexLibraryBody: "Declare dependências explicitamente e torne clara a ordem de inicialização e o comportamento em caso de falha.",
    dexIntegrityTitle: "Verificação de integridade",
    dexIntegrityBody: "Quando a ponte aceitar checksum, verifique o artefato esperado antes de carregá-lo.",
    dexVersionTitle: "Compatibilidade de versão",
    dexVersionBody: "Uma API presente em um build pode faltar em outro; valide na versão atual do código-fonte.",
    safetyTitle: "Pesquisa autorizada, segurança e GPL",
    safetyLead: "Use o app e os plugins apenas para aprendizado, testes e diagnóstico em dispositivos e redes próprios ou explicitamente autorizados.",
    safetyUseTitle: "Limites claros",
    safetyUseBody: "Não use o projeto para clonar cartões de pagamento ou transporte, roubar credenciais, interferir em comunicações de rádio, realizar negação de serviço ou enviar spam. Respeite consentimento, leis aplicáveis e regras das plataformas.",
    pluginTrustTitle: "Plugins são código executável",
    pluginTrustBody: "Revise o código-fonte de um plugin antes de instalá-lo. Um plugin pode acessar capacidades do app concedidas em runtime; não instale código de fontes não confiáveis.",
    licenseTitle: "GNU General Public License v3.0",
    licenseBody: "ErikrafT Multi-tool é um fork evoluído do unvoiddd/Dolphy-App. O projeto é distribuído sob GNU GPL v3.0 e mantém atribuição clara ao upstream.",
    readLicense: "Ler a licença",
    languageAction: "Mudar idioma para inglês",
    homeTitle: "ErikrafT Multi-tool — Android Hardware & Wireless Lab",
    homeDescription: "ErikrafT Multi-tool: ferramentas Android para Bluetooth, infravermelho, NFC, HID, rede local e plugins Python.",
    docsPageTitle: "Docs de plugins — ErikrafT Multi-tool",
    docsDescription: "Documentação de plugins e arquitetura do ErikrafT Multi-tool: formato .dolphyplugin, capacidades de hardware, segurança e build.",
    copySuccess: "Copiado!",
    copyFailure: "Falha ao copiar",
    brandHome: "ErikrafT Multi-tool — início",
    mainNav: "Navegação principal",
    projectLinks: "Links do projeto",
    hardwareTable: "Modelo de capacidade de hardware"
  },
  en: {
    skip: "Skip to content",
    navHome: "Home",
    navDocs: "Plugin docs",
    heroEyebrow: "OPEN ANDROID HARDWARE & WIRELESS LAB",
    heroTitleA: "Explore the",
    heroTitleB: "Hardware.",
    heroLead: "ErikrafT Multi-tool brings Bluetooth/BLE, Infrared, NFC, HID, local network and Python plugin tools together in a Material 3 Expressive interface — with clear details on what runs natively, through an external adapter or with Root.",
    downloadApk: "Download APK",
    roadmap: "Roadmap",
    plugins: "Plugins",
    badgeText: "Pocket hardware lab",
    modulesEyebrow: "ONE APP. MORE POSSIBILITIES.",
    modulesTitle: "Tools for the connected world.",
    modulesLead: "Explore protocols, inspect compatible hardware and run practical diagnostics from one Android app.",
    featureBluetoothTitle: "Bluetooth, BLE & Chat",
    featureBluetoothBody: "NRF/BLE scanner, GATT inspection, advertising presets and Nearby BLE Chat without internet.",
    featureInfraredTitle: "Infrared & HID",
    featureInfraredBody: "Flipper-IRDB collections, .ir import, transmission through built-in IR or USB, Bluetooth HID keyboard/mouse and USB Gadget mode (with Root).",
    featureNfcTitle: "NFC, Network & Media",
    featureNfcBody: "NDEF read/write, HCE Type 4 emulation, LAN scanner, RTSP cameras, IPP/IPPS printers, local audio server, QR and Cast/DLNA.",
    featurePluginsTitle: "Python Plugins & Roadmap",
    featurePluginsBody: "Chaquopy engine and .dolphyplugin files for creating Material 3 screens in Python. The roadmap tracks planned Sub-GHz, RFID and SDR phases.",
    featureShareTitle: "Beam & Quick Share with files",
    featureShareBody: "Send text, PDF, ZIP or APK through Android Beam (NDEF URI push) and the Nearby/Quick Share channels, with a per-target log and share-sheet fallback.",
    featurePlugTitle: "Local smart plug",
    featurePlugBody: "Real control of Tuya-compatible plugs over the local TCP 6668 protocol — turn on, turn off, read state and run weekly schedules through Android alarms.",
    featureCertTitle: "Certificate in any file",
    featureCertBody: "Generate an X.509, load a certificate plus any target file, embed or remove the envelope, and re-seal in bypass mode for lab work.",
    featureTilesTitle: "Quick Settings for the foreground app",
    featureTilesBody: "Minimize, Close app, Kill processes and End everything tiles, using Shizuku/root to identify and stop the foreground package.",
    pluginEyebrow: "MADE TO BE EXTENDED",
    pluginTitle: "Turn ideas into tools.",
    pluginLead: "The Chaquopy Python runtime provides a way to extend the app. Capabilities depend on available hardware and permissions — external and privileged requirements are made explicit.",
    nativePoint: "Mobile Native — APIs and hardware built into the phone.",
    externalPoint: "External Hardware — compatible USB/Bluetooth accessories.",
    privilegedPoint: "Privileged — specific features requiring Root, Shizuku or a compatible kernel.",
    readDocs: "Read plugin docs",
    phonePreview: "ErikrafT Multi-tool interface preview",
    phoneScreenAlt: "ErikrafT Multi-tool modules screen",
    ctaEyebrow: "READY TO EXPLORE?",
    ctaTitle: "Download or build ErikrafT Multi-tool.",
    ctaBody: "Debug builds are available in GitHub Actions Artifacts. The source code is open and distributed under the GNU GPL-3.0 license.",
    contact: "Contact",
    footerTagline: "com.erikraft.tool · Android Hardware & Wireless Lab",
    upstream: "Forked from unvoiddd/Dolphy-App",
    docsEyebrow: "PLUGIN DOCUMENTATION",
    docsTitle: "Build tools for the hardware you have.",
    docsLead: "A practical reference for Python plugins, Android integration and ErikrafT Multi-tool hardware capabilities. Format compatibility does not mean every feature is available on every device.",
    quickStart: "Quick start",
    examples: "Plugin examples",
    docsSearch: "Search documentation",
    tocStart: "GETTING STARTED",
    tocOverview: "Overview",
    tocHardware: "Hardware Model",
    tocQuick: "Quick Start",
    tocInterface: "INTERFACE",
    tocUi: "Expressive UI",
    tocSettings: "Plugin Settings",
    tocIntegration: "INTEGRATION",
    tocAppIntegration: "App Integration",
    tocScreenHooks: "Screen Hooks",
    tocActions: "Actions & Services",
    tocNative: "NATIVE & BUILD",
    tocBuild: "Build & SDK",
    tocDex: "DEX & Libraries",
    tocSafety: "Safety & GPL",
    docsTocLabel: "Documentation contents",
    overviewTitle: "A readable file, a native app",
    overviewLead: "Plugins use Python 3.11 through Chaquopy and render native Jetpack Compose UI inside ErikrafT Multi-tool.",
    overviewScreenTitle: "Create screens",
    overviewScreenBody: "Build tools with Compose components, callbacks and plugin state.",
    overviewHookTitle: "Integrate with the app",
    overviewHookBody: "Register modules and use the explicit hooks and extension points exposed by the app.",
    overviewHardwareTitle: "Respect device capabilities",
    overviewHardwareBody: "Check device, permission and accessory requirements before offering a hardware feature.",
    overviewSourceTitle: "Inspect the source",
    overviewSourceBody: "Plugin files are executable code; review what they do before installing them.",
    formatTitle: "Upstream-compatible plugin format",
    formatBody: "ErikrafT Multi-tool supports .dolphyplugin packages from its upstream Dolphy-App lineage. The .erikraftplugin extension is also supported. Both are readable UTF-8 Python files; compatibility does not guarantee identical device APIs across app versions.",
    hardwareTitle: "Three honest capability classes",
    hardwareLead: "The same feature can need different hardware or privileges on different Android devices. The app distinguishes what is built in, what needs an accessory and what needs elevated support.",
    tableClass: "Capability",
    tableWhat: "What it means",
    tableNeeds: "Examples & requirements",
    nativeMeaning: "Uses APIs and components built into the phone, when present.",
    nativeExamples: "BLE, NFC HCE, built-in IR, LAN. Android 12+ Bluetooth: runtime permissions; HCE: compatible device.",
    externalMeaning: "Depends on a connected, compatible external accessory.",
    externalExamples: "IR adapters and USB/Bluetooth peripherals; USB Host and permissions/connection depend on the phone and adapter.",
    privilegedMeaning: "Requires system privileges that are not available on every device.",
    privilegedExamples: "USB Gadget HID and specific kernel support; Root, Shizuku or compatible firmware may be required.",
    permissionBluetooth: "Android 12+ requires runtime Bluetooth permissions. Features depend on the radio and OS version.",
    permissionNfc: "Requires NFC and device support for Host Card Emulation.",
    permissionIr: "IR requires a built-in emitter or compatible adapter; USB requires Host and supported hardware.",
    permissionLan: "Local discovery needs network access; multicast depends on the network and OS.",
    truthTitle: "Availability is not universal",
    truthBody: "A listed feature does not mean the phone has the component, Android permits the operation or the accessory is connected. Check local conditions before starting an action.",
    quickTitle: "Quick start: a simple module",
    quickLead: "Save a UTF-8 text file with the .dolphyplugin extension. This example registers a card and returns a native screen.",
    copy: "Copy",
    fileTitle: "Where to start",
    fileBody: "Compare the runnable starter at",
    fileBodyEnd: "with the current app runtime before relying on an API.",
    uiTitle: "Expressive UI, rendered natively",
    uiLead: "Plugins describe a UI tree in Python; the app renders native Jetpack Compose components using its current theme.",
    uiMaterial: "Components follow the active app theme; plugin UI is not a browser page.",
    uiCallbacks: "Callbacks connect UI events to plugin functions and state.",
    uiBridge: "The runtime exposes the bridge to plugin code; use documented APIs and check their return values.",
    settingsTitle: "Plugin settings & lifecycle",
    settingsLead: "Keep plugin setup and teardown explicit. State and settings should be resilient to a screen being opened more than once.",
    lifeLoad: "Plugin loaded",
    lifeLoadBody: "Register modules and initialize lightweight state.",
    lifeScreen: "Screen created",
    lifeScreenBody: "Render the screen and connect user actions.",
    lifeSettings: "Settings updated",
    lifeSettingsBody: "Persist only values the plugin needs.",
    lifeUnload: "Plugin unloaded",
    lifeUnloadBody: "Stop work and release owned resources.",
    settingsSafeTitle: "Failure handling matters",
    settingsSafeBody: "Do not assume plugin code is sandboxed. Keep hardware access scoped, handle unavailable permissions and make recovery behavior clear.",
    integrationTitle: "Integrate at documented extension points",
    integrationLead: "Plugin hooks are intentional integration points in the app, not unrestricted interception of arbitrary Kotlin code.",
    integrationModule: "Module registration",
    integrationModuleBody: "Add a plugin entry point in a supported section and render its screen through the UI bridge.",
    integrationHooks: "Screen and action hooks",
    integrationHooksBody: "Hooks run only where the app dispatches an exposed hook or named action.",
    integrationHardware: "Hardware APIs",
    integrationHardwareBody: "Access depends on the platform API, permission state, device feature and optional accessory.",
    integrationTruthTitle: "No implicit global hooks",
    integrationTruthBody: "A plugin cannot assume it can patch every screen, action, system service or app function. A new named hook requires a corresponding integration point in the app code.",
    screenTitle: "Screen hooks",
    screenLead: "Where supported, screen hooks can contribute plugin UI to an app route. Their effect and priority depend on the hook mode.",
    modeOverlay: "Adds a plugin layer over a supported route.",
    modePlacement: "Places plugin UI at a supported edge of the screen.",
    modeFab: "Adds a compact floating action UI where the route supports it.",
    modeReplace: "Provides replacement UI at the hook point; this does not patch bytecode or guarantee that the underlying screen stops running.",
    routeTitle: "Route matching",
    routeBody: "Use only route names and patterns supported by the current app build. Route names and available hooks may change; inspect matching source and examples when targeting a specific screen.",
    actionsTitle: "Actions & services",
    actionsLead: "Named action hooks and service providers run only through explicit dispatch points that the app currently exposes.",
    actionHookBody: "Participates in a named action pipeline where the app calls that action hook.",
    serviceHookBody: "Offers an implementation for a service explicitly requested by the app.",
    priorityBody: "Ordering is meaningful only within the hook or provider dispatch supported by the runtime.",
    actionTruthTitle: "Check the runtime contract",
    actionTruthBody: "The public integration surface is tied to the installed ErikrafT Multi-tool version. Review current repository examples and the plugin bridge before relying on a particular hook name or hardware service.",
    buildTitle: "Build & SDK",
    buildLead: "The project uses Kotlin, Jetpack Compose, Chaquopy, Android SDK 36 and a minimum Android API level of 26.",
    specLanguage: "Primary language",
    specUi: "UI toolkit",
    specPython: "Python runtime",
    specAndroid: "Android SDK",
    specMinimum: "Minimum OS",
    specGradle: "Build system",
    specAdaptive: "App icons",
    buildCommands: "Build and test commands",
    buildTipTitle: "Build locally",
    buildTipBody: "Install a compatible JDK and Android SDK, then run the command from the repository root. CI workflow artifacts are debug builds; releases are published separately.",
    dexTitle: "DEX & libraries",
    dexLead: "Advanced plugins may package compatible DEX code or share library plugins. These capabilities are version- and runtime-dependent.",
    dexLoadTitle: "DEX loading",
    dexLoadBody: "Use only trusted, reviewed code that matches the app's Android runtime and supported plugin APIs.",
    dexLibraryTitle: "Library dependencies",
    dexLibraryBody: "Declare dependencies explicitly and make startup order and failure behavior clear.",
    dexIntegrityTitle: "Integrity checks",
    dexIntegrityBody: "Where a bridge accepts a checksum, verify the expected artifact before loading it.",
    dexVersionTitle: "Version compatibility",
    dexVersionBody: "An API present in one build may not exist in another; validate against the current source.",
    safetyTitle: "Authorized research, safety & GPL",
    safetyLead: "Use the app and plugins only for learning, testing and diagnostics on devices and networks you own or are explicitly authorized to assess.",
    safetyUseTitle: "Clear boundaries",
    safetyUseBody: "Do not use the project to clone payment or transit cards, steal credentials, jam radio communications, conduct denial-of-service, or send spam. Respect consent, applicable law and platform rules.",
    pluginTrustTitle: "Plugins are executable code",
    pluginTrustBody: "Review a plugin's source before installing it. A plugin may have access to app capabilities granted at runtime; do not install code from a source you do not trust.",
    licenseTitle: "GNU General Public License v3.0",
    licenseBody: "ErikrafT Multi-tool is a fork evolved from unvoiddd/Dolphy-App. The project is distributed under GNU GPL v3.0 and retains clear upstream attribution.",
    readLicense: "Read license",
    languageAction: "Switch language to Portuguese",
    homeTitle: "ErikrafT Multi-tool — Android Hardware & Wireless Lab",
    homeDescription: "ErikrafT Multi-tool: Android tools for Bluetooth, infrared, NFC, HID, local networks and Python plugins.",
    docsPageTitle: "Plugin docs — ErikrafT Multi-tool",
    docsDescription: "Plugin and architecture documentation for ErikrafT Multi-tool: .dolphyplugin format, hardware capabilities, safety and builds.",
    copySuccess: "Copied!",
    copyFailure: "Could not copy",
    brandHome: "ErikrafT Multi-tool home",
    mainNav: "Main navigation",
    projectLinks: "Project links",
    hardwareTable: "Hardware capability model"
  }
};

const page = document.body.dataset.page;
const languageButton = document.querySelector("[data-language-toggle]");
const languageLabel = document.querySelector("[data-language-label]");
const searchInput = document.querySelector("[data-doc-search]");
let currentLanguage = localStorage.getItem("erikraft-site-language") === "en" ? "en" : "pt-BR";

function applyLanguage(language) {
  currentLanguage = language;
  const dictionary = translations[language];
  if (page === "home" || page === "docs") document.documentElement.lang = language;

  document.querySelectorAll("[data-i18n]").forEach((element) => {
    const translation = dictionary[element.dataset.i18n];
    if (translation !== undefined) element.textContent = translation;
  });

  document.querySelectorAll("[data-i18n-placeholder]").forEach((element) => {
    const translation = dictionary[element.dataset.i18nPlaceholder];
    if (translation !== undefined) element.setAttribute("placeholder", translation);
  });

  document.querySelectorAll("[data-i18n-aria-label]").forEach((element) => {
    const translation = dictionary[element.dataset.i18nAriaLabel];
    if (translation !== undefined) element.setAttribute("aria-label", translation);
  });

  document.querySelectorAll("[data-i18n-alt]").forEach((element) => {
    const translation = dictionary[element.dataset.i18nAlt];
    if (translation !== undefined) element.setAttribute("alt", translation);
  });

  if (languageLabel) languageLabel.textContent = language === "en" ? "EN" : "PT";
  if (languageButton) languageButton.setAttribute("aria-label", dictionary.languageAction);

  const description = document.querySelector('meta[name="description"]');
  if (page === "docs" || page === "home") {
    document.title = page === "docs" ? dictionary.docsPageTitle : dictionary.homeTitle;
    if (description) {
      description.setAttribute("content", page === "docs" ? dictionary.docsDescription : dictionary.homeDescription);
    }
  }

  if (searchInput) filterDocumentation(searchInput.value);
}

function normalizeText(value) {
  return value.toLocaleLowerCase(currentLanguage).normalize("NFD").replace(/[\u0300-\u036f]/g, "");
}

function filterDocumentation(query) {
  if (!searchInput) return;
  const normalizedQuery = normalizeText(query.trim());
  const links = [...document.querySelectorAll(".docs-toc a[href^='#']")];

  links.forEach((link) => {
    const section = document.querySelector(link.getAttribute("href"));
    if (!section) return;
    const searchableText = normalizeText(`${link.textContent} ${section.textContent}`);
    const matches = !normalizedQuery || searchableText.includes(normalizedQuery);
    link.hidden = !matches;
    section.hidden = !matches;
  });

  document.querySelectorAll(".toc-group").forEach((group) => {
    group.hidden = !group.querySelector(".docs-toc a:not([hidden])");
  });

  if (normalizedQuery) {
    document.querySelectorAll(".doc-section:not([hidden])").forEach((section) => section.classList.add("search-match"));
  } else {
    document.querySelectorAll(".doc-section.search-match").forEach((section) => section.classList.remove("search-match"));
  }
}

function showCopyFeedback(button, success) {
  const label = button.querySelector("[data-i18n='copy']");
  if (!label) return;
  const dictionary = translations[currentLanguage];
  const original = dictionary.copy;
  label.textContent = success ? dictionary.copySuccess : dictionary.copyFailure;
  button.classList.toggle("copy-error", !success);
  window.setTimeout(() => {
    label.textContent = translations[currentLanguage].copy;
    button.classList.remove("copy-error");
  }, 1800);
}

async function copyCode(button) {
  const code = button.closest(".code-card")?.querySelector("pre code");
  if (!code) return;

  try {
    await navigator.clipboard.writeText(code.textContent);
    showCopyFeedback(button, true);
  } catch {
    showCopyFeedback(button, false);
  }
}

document.querySelectorAll(".copy-code").forEach((button) => {
  button.addEventListener("click", () => copyCode(button));
});

document.querySelectorAll(".brand img").forEach((image) => {
  image.addEventListener("error", () => {
    image.hidden = true;
    const fallback = image.nextElementSibling;
    if (fallback?.classList.contains("logo-fallback")) fallback.hidden = false;
  }, { once: true });
});

document.querySelectorAll(".phone-shot").forEach((image) => {
  image.addEventListener("error", () => {
    image.hidden = true;
    const fallback = image.nextElementSibling;
    if (fallback?.classList.contains("phone-fallback")) fallback.hidden = false;
  }, { once: true });
});

if (languageButton) {
  languageButton.addEventListener("click", () => {
    const nextLanguage = currentLanguage === "en" ? "pt-BR" : "en";
    localStorage.setItem("erikraft-site-language", nextLanguage);
    applyLanguage(nextLanguage);
  });
}

if (searchInput) {
  searchInput.addEventListener("input", () => filterDocumentation(searchInput.value));

  const tocLinks = [...document.querySelectorAll(".docs-toc a[href^='#']")];
  const sections = tocLinks
    .map((link) => document.querySelector(link.getAttribute("href")))
    .filter((section) => section);

  const observer = new IntersectionObserver((entries) => {
    const visibleEntries = entries.filter((entry) => entry.isIntersecting && !entry.target.hidden);
    if (!visibleEntries.length) return;
    const activeId = visibleEntries.sort((first, second) => first.boundingClientRect.top - second.boundingClientRect.top)[0].target.id;
    tocLinks.forEach((link) => {
      const active = link.hash === `#${activeId}`;
      link.classList.toggle("active", active);
      if (active) link.setAttribute("aria-current", "location");
      else link.removeAttribute("aria-current");
    });
  }, { rootMargin: "-18% 0px -68% 0px", threshold: 0 });

  sections.forEach((section) => observer.observe(section));
}

applyLanguage(currentLanguage);
