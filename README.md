<div align="center">
  <img src="assets/prints/capa.png" alt="Kalyflix" width="720" />
  <p>App de filmes, séries e TV ao vivo para Android TV.<br />Versão não oficial do <a href="https://github.com/NuvioMedia/NuvioTV">Nuvio TV</a>.</p>
</div>

> [!WARNING]
> **Ainda em desenvolvimento.** O Kalyflix muda toda hora e pode ter erros. Por enquanto, não é recomendado para uso no dia a dia. Se você quer algo estável, use o [Nuvio TV oficial](https://github.com/NuvioMedia/NuvioTV/releases/latest).

## Como é

![Tela inicial](assets/prints/inicio.jpg)

| Página do título | Episódios |
|:---:|:---:|
| ![Página do título](assets/prints/titulo.jpg) | ![Episódios](assets/prints/episodios.jpg) |
| **Próximo episódio** | **TV ao vivo** |
| ![Próximo episódio](assets/prints/proximo-episodio.jpg) | ![TV ao vivo](assets/prints/tv-ao-vivo.jpg) |

## O que tem de diferente

- **Visual próprio:** tela inicial, página do título, episódios e player redesenhados
- **TV ao vivo:** use a sua própria lista, com guia de programação e favoritos
- **Player:** pular abertura e créditos, capítulos e aviso do próximo episódio
- **Legendas:** sincronia pela fala, atraso salvo por série e tradução por IA com a sua chave
- **Arte:** escolha o pôster e o logo de cada título

## Instalar

1. Baixe o APK na página de [versões](https://github.com/KalidoraBR/Kalyflix/releases/latest).
2. Abra o arquivo na sua Android TV e permita a instalação.
3. Em **Ajustes › Layout**, escolha **Piloto** para usar o visual novo.

Precisa de Android 7 ou mais novo. O APK é para aparelhos ARM (`armeabi-v7a`) e fica instalado ao lado do Nuvio oficial, sem substituir.

## Bom saber

O Kalyflix não traz filmes, séries nem canais. Ele só organiza e toca as fontes que você mesmo adiciona. Os prints usam conteúdo de demonstração, e as artes pertencem aos seus donos.

<details>
<summary>Compilar o código</summary>

Você precisa de JDK 17, Android SDK e NDK 29. Copie `local.example.properties` para `local.properties`, preencha os valores e rode:

```bash
./gradlew :app:assembleFullDebug
```

</details>

## Créditos e licença

Feito em cima do [Nuvio TV](https://github.com/NuvioMedia/NuvioTV). Todo o crédito da base é da equipe do Nuvio, que não tem ligação com esta versão. Licença [GPL-3.0](LICENSE).
