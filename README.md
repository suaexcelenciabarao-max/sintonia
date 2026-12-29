<p align="center"><img src="imagens/sintonia.png" alt="Sintonia" width="640"></p>

<p align="center">
Um player de IPTV em português para <b>Android TV</b> e <b>celular Android</b>.<br>
TV ao vivo, filmes, séries e os jogos do dia, com a lista que você já tem.
</p>

<p align="center">
<a href="https://github.com/suaexcelenciabarao-max/sintonia/releases/latest/download/Sintonia-TV.apk"><img src="https://img.shields.io/badge/Baixar_para_TV-FF6B4A?style=for-the-badge&logo=androidtv&logoColor=white" alt="Baixar para TV" height="42"></a>
&nbsp;
<a href="https://github.com/suaexcelenciabarao-max/sintonia/releases/latest/download/Sintonia-Celular.apk"><img src="https://img.shields.io/badge/Baixar_para_celular-FF6B4A?style=for-the-badge&logo=android&logoColor=white" alt="Baixar para celular" height="42"></a>
</p>

<p align="center">Na TV, com o app <b>Downloader</b>, digite o código <b>1776989</b></p>

> O Sintonia é só o player. Ele **não fornece canais, filmes, séries nem listas**: você usa a lista do serviço que contratou e responde pelo que assiste.

<p align="center">
<img src="imagens/jogos.png" alt="Jogos do dia, com placar e canal" width="240">
<img src="imagens/opcoes.png" alt="Opções durante um canal" width="240">
<img src="imagens/atualizacao.png" alt="Aviso de versão nova" width="240"><br>
<sub>Telas do celular, com canais e filmes de exemplo.</sub>
</p>

## O que ele faz

- **TV ao vivo** com guia de programação, favoritos em grupos e vários canais na mesma tela
- **Filmes e séries** com sinopse, elenco, trailer e continuar de onde parou
- **Esportes**: jogos do dia, placar, estatísticas e aviso de gol dos seus times
- **Perfis** para cada pessoa da casa, área infantil e controle dos pais com PIN
- **Gravação** de canais na TV e **filmes baixados** no celular
- **No celular**: janelinha por cima dos outros apps, som com a tela apagada e transmissão para a TV

Aceita lista M3U ou usuário e senha (Xtream Codes).

## Como instalar

**No celular**

1. Toque em **Baixar para celular**, ali em cima.
2. Abra o arquivo baixado. Se o Android pedir, permita instalar por essa fonte.
3. Abra o Sintonia e entre com a sua lista.

**Na TV ou TV box com Android TV ou Google TV**

1. Na TV, instale o app **Downloader**, da loja da própria TV.
2. Digite o código **`1776989`** e espere alguns segundos: o download começa sozinho.
3. Quando a TV pedir, permita que o Downloader instale apps e confirme.

O código sempre baixa a versão mais nova. Se ele não abrir, digite o endereço completo: `github.com/suaexcelenciabarao-max/sintonia/releases/latest/download/Sintonia-TV.apk`

Funciona do Android 6 em diante. TVs Samsung e LG não instalam apps do Android.

## Atualizações

O próprio app avisa quando sai uma versão nova. Listas, perfis, favoritos e histórico continuam como estavam.

- **Conferir na hora:** Configurações → Atualização → **Verificar atualizações**.
- **Na primeira vez**, o Android pede para liberar o Sintonia a instalar atualizações.
- **Depois disso**, no Android 12 em diante, o app pode se atualizar sozinho quando você sai dele. Dá para desligar em *Atualizar sozinho*. Nos mais antigos, o Android sempre pergunta antes.

> Quem tem o Sintonia TV até a 1.0 beta 5, ou o Celular até a 1.0 beta 8, precisa baixar aqui uma vez. Dali em diante o app cuida disso.

As versões são *beta*: se algo não funcionar, conte em [Issues](https://github.com/suaexcelenciabarao-max/sintonia/issues).

## Código

Feito em Kotlin com Jetpack Compose. A pasta [`tv`](tv) é o app da TV e a [`celular`](celular), o do celular.

```
cd tv        && gradle :app:assembleRelease
cd celular   && gradle :app:assembleCelularRelease
```

Precisa de JDK 17 ou mais novo, Gradle 8.13 ou mais novo e Android SDK 35. A chave de assinatura não está aqui, então um APK montado por você não atualiza o app oficial.

Licença [GPL-3.0](LICENSE). O som Dolby e DTS usa o decodificador FFmpeg do [Jellyfin](https://github.com/jellyfin/jellyfin-androidx-media), também GPL-3.0. A letra é a Outfit, sob a licença SIL Open Font 1.1.

<p align="center"><sub>Feito por B@rão</sub></p>
