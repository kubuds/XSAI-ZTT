import mill._, scalalib._

val ws = os.Path(sys.env("MILL_WORKSPACE_ROOT"))

object ztt extends ScalaModule {
  override def millSourcePath = ws
  override def sources = T.sources(ws / "src" / "main" / "scala", ws / ".." / "rocket-chip" / "hardfloat" / "hardfloat" / "src" / "main" / "scala")

  def scalaVersion = "2.13.15"

  override def scalacOptions = Seq(
    "-language:reflectiveCalls",
    "-Ymacro-annotations",
  )

  def ivyDeps = Agg(
    ivy"org.chipsalliance::chisel:6.7.0"
  )

  def scalacPluginIvyDeps = Agg(
    ivy"org.chipsalliance:::chisel-plugin:6.7.0"
  )

  object test extends ScalaTests with TestModule.ScalaTest {
    override def millSourcePath = ws
    override def sources = T.sources(ws / "test" / "src" / "scala")
    def ivyDeps = Agg(
      ivy"edu.berkeley.cs::chiseltest:6.0.0",
      ivy"org.scalatest::scalatest:3.2.19",
    )
  }
}

