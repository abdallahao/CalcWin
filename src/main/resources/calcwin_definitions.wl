(* CalcWin mathematical helpers.
   Angle wrappers allow the input and result to use degrees or gradians. *)

Permutation[n_, k_] := Factorial[n] / Factorial[n - k];
Nullity[m_] := Last[Dimensions[m]] - MatrixRank[m];

SinDegree[x_] := Sin[x * Pi / 180];
SinGradian[x_] := Sin[x * Pi / 200];
CosDegree[x_] := Cos[x * Pi / 180];
CosGradian[x_] := Cos[x * Pi / 200];
TanDegree[x_] := Tan[x * Pi / 180];
TanGradian[x_] := Tan[x * Pi / 200];
CotDegree[x_] := Cot[x * Pi / 180];
CotGradian[x_] := Cot[x * Pi / 200];
SecDegree[x_] := Sec[x * Pi / 180];
SecGradian[x_] := Sec[x * Pi / 200];
CscDegree[x_] := Csc[x * Pi / 180];
CscGradian[x_] := Csc[x * Pi / 200];

ArcSinDegree[x_] := ArcSin[x] * 180 / Pi;
ArcSinGradian[x_] := ArcSin[x] * 200 / Pi;
ArcCosDegree[x_] := ArcCos[x] * 180 / Pi;
ArcCosGradian[x_] := ArcCos[x] * 200 / Pi;
ArcTanDegree[x_] := ArcTan[x] * 180 / Pi;
ArcTanGradian[x_] := ArcTan[x] * 200 / Pi;
ArcCotDegree[x_] := ArcCot[x] * 180 / Pi;
ArcCotGradian[x_] := ArcCot[x] * 200 / Pi;
ArcSecDegree[x_] := ArcSec[x] * 180 / Pi;
ArcSecGradian[x_] := ArcSec[x] * 200 / Pi;
ArcCscDegree[x_] := ArcCsc[x] * 180 / Pi;
ArcCscGradian[x_] := ArcCsc[x] * 200 / Pi;

ArcTanDegree[x_, y_] := ArcTan[x, y] * 180 / Pi;
ArcTanGradian[x_, y_] := ArcTan[x, y] * 200 / Pi;
ArgDegree[x_] := Arg[x] * 180 / Pi;
ArgGradian[x_] := Arg[x] * 200 / Pi;
VectorAngleDegree[x_, y_] := VectorAngle[x, y] * 180 / Pi;
VectorAngleGradian[x_, y_] := VectorAngle[x, y] * 200 / Pi;
